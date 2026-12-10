RotoSetup {
  const kMaxControls = 32;
  const kBankSize = 8;
  const kNumPages = 4;
  const kMaxNumSteps = 16;
  const kLSBOffset = 32;
  const kDefaultKeys = #[\colour, \ledOnColour, \ledOffColour];

  var <index;
  var <name;
  var <channel;
  var <ccOffset;
  var <switchCcOffset;
  var <defaults;
  var <knobParams;
  var <switchParams;
  var lookup;
  var <midiHandler;

  *new { |index = 0, name, channel, knobs, switches, ccOffset = 0, switchCcOffset, defaults|
    ^super.new.init(
      index,
      name,
      channel ?? { (index % 16) + 1 },
      knobs,
      switches,
      ccOffset,
      switchCcOffset ?? { ccOffset + this.calculateSwitchOffset.() },
      defaults
    );
  }

  // Switch CCs start at (8 * 4 + 32) to allow room for 32 14bit knobs before the switch CCs begin
  // Otherwise they will overlap and conflict
  *calculateSwitchOffset {
    ^(kBankSize * kNumPages) + kLSBOffset;
  }

  init { |argIndex, argName, argChannel, argKnobs, argSwitches, argCcOffset, argSwitchCcOffset, argDefaults|
    index = argIndex;
    name = argName;
    channel = argChannel;
    ccOffset = argCcOffset;
    switchCcOffset = argSwitchCcOffset;
    defaults = argDefaults ?? ();

    defaults.keysDo { |key|
      if (kDefaultKeys.includes(key).not) {
        Error("RotoSetup: defaults only supports %, got %".format(kDefaultKeys, key)).throw;
      };
    };

    argKnobs = argKnobs ?? [];
    argSwitches = argSwitches ?? [];

    this.validateControls(argKnobs, ccOffset, "knobs");
    this.validateControls(argSwitches, switchCcOffset, "switches");

    knobParams = argKnobs.collect { |assoc, i| this.makeKnobParam(assoc.key, assoc.value, i) };
    switchParams = argSwitches.collect { |assoc, i| this.makeSwitchParam(assoc.key, assoc.value, i) };

    this.prCreateLookup;

    if ((knobParams.collect(_.cc).asSet & switchParams.collect(_.cc).asSet).notEmpty) {
      Error("RotoSetup: knob and switch CCs overlap, check ccOffset and switchCcOffset").throw;
    };
  }

  prCreateLookup {
    lookup = IdentityDictionary.new;

    this.params.do { |param|
      if (lookup[param.key].notNil) { Error("RotoSetup: duplicate key %".format(param.key)).throw };
      lookup[param.key] = param;
      // Keys are also reachable as methods (setup.decay), so they can't shadow real ones
      if (this.respondsTo(param.key)) {
        Error("RotoSetup: key % clashes with a RotoSetup method, choose another key".format(param.key)).throw;
      };
    };
  }

  validateControls { |controls, offset, label|
    if (controls.size > kMaxControls) {
      Error("RotoSetup: at most % % per setup".format(kMaxControls, label)).throw;
    };
    if (offset + controls.size > 128) {
      Error("RotoSetup: CCs for % would exceed 127, check the offset".format(label)).throw;
    };
  }

  // Event entries pass through, anything else is wrapped as (spec: entry). Setup defaults fill the gaps.
  optionsFor { |entry|
    ^this.withDefaults(if (entry.isKindOf(Event)) { entry } { (spec: entry) });
  }

  withDefaults { |opts|
    ^defaults.copy.putAll(opts);
  }

  prCreateSpec { |input|
    var spec = input.asSpec;

    if (spec.isNil) {
      RotoLogger.getInstance.logError("Error when converting '%' to a spec. Must provide a valid spec".format(input));
    };

    ^spec;
  }

  makeKnobParam { |key, entry, controlIndex|
    var hapticMode, steps, knob;
    var opts = this.optionsFor(entry);
    var spec = this.prCreateSpec(opts[\spec] ?? key);

    if (ControlMode.isNRPN(opts[\controlMode] ?? "")) {
      RotoLogger.getInstance.logWarn("NRPN can be configured on device but MIDI receive is not yet supported.");
    };

    this.validateSpec(key, spec);

    hapticMode = opts[\hapticMode] ?? { this.knobHapticModeFor(spec) };
    steps = if (hapticMode == \step) { opts[\steps] ?? { this.stepNamesFor(spec) } } { [] };

    knob = RotoKnob(
      setup: opts[\setup] ?? index,
      control: opts[\control] ?? controlIndex,
      controlMode: opts[\controlMode],
      channel: opts[\channel] ?? channel,
      param: opts[\param] ?? { ccOffset + controlIndex },
      name: (opts[\name] ?? key).asString,
      colour: opts[\colour],
      hapticMode: hapticMode,
      steps: steps
    );

    ^RotoParam(key, spec, knob);
  }

  makeSwitchParam { |key, entry, controlIndex|
    var opts, spec, hapticMode, steps, switch, numSteps;

    // \push and \toggle are haptic modes, not spec names
    opts = if ([\push, \toggle].includes(entry)) {
      this.withDefaults((hapticMode: entry))
    } {
      this.optionsFor(entry)
    };

    if (ControlMode.isNRPN(opts[\controlMode] ?? "")) {
      RotoLogger.getInstance.logWarn("NRPN can be configured on device but MIDI receive is not yet supported.");
    };

    spec = this.prCreateSpec(opts[\spec] ?? { ControlSpec(0, 1, step: 1) });

    this.validateSpec(key, spec);

    hapticMode = opts[\hapticMode] ?? \toggle;
    numSteps = this.numStepsFor(spec);

    // A toggle with more than 2 values cycles through named steps
    steps = if ((hapticMode == \toggle) and: { numSteps.notNil and: { numSteps > 2 } }) {
      opts[\steps] ?? { this.stepNamesFor(spec) }
    } {
      opts[\steps] ?? []
    };

    switch = RotoSwitch(
      setup: opts[\setup] ?? index,
      control: opts[\control] ?? controlIndex,
      controlMode: opts[\controlMode],
      channel: opts[\channel] ?? channel,
      param: opts[\param] ?? { switchCcOffset + controlIndex },
      name: (opts[\name] ?? key).asString,
      colour: opts[\colour],
      ledOnColour: opts[\ledOnColour],
      ledOffColour: opts[\ledOffColour],
      hapticMode: hapticMode,
      steps: steps
    );

    ^RotoParam(key, spec, switch);
  }

  validateSpec { |key, spec|
    var numSteps = this.numStepsFor(spec);
    if (spec.isNil) { Error("RotoSetup: no spec found for %".format(key)).throw };

    // Exponential mapping is undefined across or at 0, map returns nan
    if (spec.warp.isKindOf(ExponentialWarp) and: { (spec.minval * spec.maxval) <= 0 }) {
      Error(
        "RotoSetup: % has an \\exp spec from % to %, which can't include 0. "
        "Use a non-zero range with the same sign, or a curve warp e.g. ControlSpec(0, 10, 4)"
        .format(key, spec.minval, spec.maxval)
      ).throw;
    };

    if ((numSteps.isNil.not) and: {numSteps > kMaxNumSteps}) {
      Error("At % num steps, this exceeds the max steps of %".format(numSteps, kMaxNumSteps)).throw;
    };
  }

  // Number of discrete values, or nil for a continuous spec
  numStepsFor { |spec|
    if (spec.step <= 0) { ^nil };
    ^((spec.maxval - spec.minval).abs / spec.step).round.asInteger + 1;
  }

  knobHapticModeFor { |spec|
    var numSteps = this.numStepsFor(spec);
    if (numSteps.notNil and: { numSteps.inclusivelyBetween(2, 16) }) { ^\step };
    if ((spec.minval != 0) and: { spec.minval == spec.maxval.neg }) { ^\centerIndent };
    ^\knob;
  }

  stepNamesFor { |spec|
    var numSteps = this.numStepsFor(spec);
    ^numSteps.collect { |i|
      var value = spec.map(i / (numSteps - 1));
      if (value == value.round) { value.asInteger.asString } { value.asString };
    };
  }

  at { |key| ^lookup[key] }

  // setup.cutoff is setup[\cutoff], so editors can complete keys like an Event's
  doesNotUnderstand { |selector ... args|
    ^lookup[selector] ?? { super.doesNotUnderstand(selector, *args) };
  }

  params { ^knobParams ++ switchParams }

  keys { ^this.params.collect(_.key) }

  knobs { ^knobParams.collect(_.config) }

  switches { ^switchParams.collect(_.config) }

  // Current mapped values, e.g. for posting or Event.use
  values {
    var event = ();
    this.params.do { |param| event[param.key] = param.value };
    ^event;
  }

  listen { |argMidiHandler|
    midiHandler = argMidiHandler;
    this.params.do(_.listen(midiHandler));
  }

  unlisten {
    this.params.do(_.unlisten);
    midiHandler = nil;
  }

  // Moves the controls on the device to their current values, see RotoParam.sendToDevice
  sendToDevice {
    this.params.do(_.sendToDevice);
  }

  free {
    this.params.do(_.free);
    midiHandler = nil;
  }

  handOverBusses { |newSetup|
    var logger = RotoLogger.getInstance();

    var transfer = {|oldParams, newParams|

      oldParams.do{|oldParam|
        newParams.do{|newParam|
          if (oldParam.config.setup == newParam.config.setup and: {oldParam.config.control == newParam.config.control}) {
            logger.logDebug("Transferring bus from % to %".format(oldParam.key, newParam.key));
            newParam.bus = oldParam.releaseBus();
            newParam.setBusRestoreBootAction();
          };
        }
      };
    };

    transfer.(this.knobParams, newSetup.knobParams);
    transfer.(this.switchParams, newSetup.switchParams);
  }
}
