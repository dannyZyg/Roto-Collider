// A set of ControlSpecs mapped onto the knobs and switches of one ROTO setup.
// The same spec lists generate the RotoKnob/RotoSwitch configs and map incoming CC values.
//
// knobs and switches are Arrays of key -> entry, in control order (control index 0, 1, 2...).
// Keys must be unique across both.
//
// Knob entry: anything that responds to asSpec (ControlSpec, Symbol, [min, max, warp...]), or
// an Event with optional keys: spec, name, colour, hapticMode, steps
//
// Switch entry: \push, \toggle, a spec (-> \toggle, with steps if the spec is stepped), or
// an Event with optional keys: hapticMode, spec, name, colour, ledOnColour, ledOffColour, steps
// The default switch spec is 0 or 1.
//
// defaults is an Event of colour, ledOnColour and/or ledOffColour applied to every control,
// overridden by an entry's own Event. ledOnColour/ledOffColour only affect switches.
//
// channel defaults to (index % 16) + 1, so RotoSetups on different setups don't receive each other's CCs.
// Setups 16 apart (e.g. 0 and 16) share a channel: pass channel explicitly if both are in use.
//
// name is the setup name shown on the device (up to 12 characters), set by RotoControl.sendSetup if given.
//
// ~setup = RotoSetup(index: 0, name: "MY SKETCH", defaults: (colour: 5, ledOnColour: 14),
//   knobs: [
//     \cutoff -> \freq,
//     \res    -> [0, 1],
//     \wave   -> ControlSpec(0, 3, step: 1),      // -> \step, 4 steps named "0".."3"
//     \pan    -> (spec: \pan, colour: 22),        // bipolar -> \centerIndent
//   ],
//   switches: [
//     \trig   -> \push,
//     \mute   -> (hapticMode: \toggle, ledOnColour: 14),
//     \octave -> [-1, 1, \lin, 1],                 // -> \toggle cycling "-1", "0", "1"
//   ]
// );
// ~setup[\trig].action = { |value| if (value > 0) { Synth(\kick) } };
// ~setup.cutoff  // same as ~setup[\cutoff]
// ~rotoControl.sendSetup(~setup);  // sends the configs and starts listening for MIDI
RotoSetup {
  const maxControls = 32;
  const maxNumSteps = 16;
  const defaultKeys = #[\colour, \ledOnColour, \ledOffColour];

  var <index, <name, <channel, <ccOffset, <switchCcOffset, <defaults;
  var <knobParams, <switchParams;
  var lookup;
  var <handler;

  // Switch CCs default to the 32 after the knob CCs so the two never collide
  *new { |index = 0, name, channel, knobs, switches, ccOffset = 0, switchCcOffset, defaults|
    ^super.new.init(
      index,
      name,
      channel ?? { (index % 16) + 1 },
      knobs,
      switches,
      ccOffset,
      switchCcOffset ?? { ccOffset + maxControls },
      defaults
    );
  }

  init { |argIndex, argName, argChannel, argKnobs, argSwitches, argCcOffset, argSwitchCcOffset, argDefaults|
    index = argIndex;
    name = argName;
    channel = argChannel;
    ccOffset = argCcOffset;
    switchCcOffset = argSwitchCcOffset;
    defaults = argDefaults ?? ();

    defaults.keysDo { |key|
      if (defaultKeys.includes(key).not) {
        Error("RotoSetup: defaults only supports %, got %".format(defaultKeys, key)).throw;
      };
    };

    argKnobs = argKnobs ?? [];
    argSwitches = argSwitches ?? [];
    this.validateControls(argKnobs, ccOffset, "knobs");
    this.validateControls(argSwitches, switchCcOffset, "switches");

    knobParams = argKnobs.collect { |assoc, i| this.makeKnobParam(assoc.key, assoc.value, i) };
    switchParams = argSwitches.collect { |assoc, i| this.makeSwitchParam(assoc.key, assoc.value, i) };

    lookup = IdentityDictionary.new;
    this.params.do { |param|
      if (lookup[param.key].notNil) { Error("RotoSetup: duplicate key %".format(param.key)).throw };
      lookup[param.key] = param;
      // Keys are also reachable as methods (setup.decay), so they can't shadow real ones
      if (this.respondsTo(param.key)) {
        Error("RotoSetup: key % clashes with a RotoSetup method, choose another key".format(param.key)).throw;
      };
    };

    if ((knobParams.collect(_.cc).asSet & switchParams.collect(_.cc).asSet).notEmpty) {
      Error("RotoSetup: knob and switch CCs overlap, check ccOffset and switchCcOffset").throw;
    };
  }

  validateControls { |controls, offset, label|
    if (controls.size > maxControls) {
      Error("RotoSetup: at most % % per setup".format(maxControls, label)).throw;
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

  makeKnobParam { |key, entry, controlIndex|
    var opts = this.optionsFor(entry);
    var spec = (opts[\spec] ?? key).asSpec;
    var hapticMode, steps, knob;

    this.validateSpec(key, spec);

    hapticMode = opts[\hapticMode] ?? { this.knobHapticModeFor(spec) };
    steps = if (hapticMode == \step) { opts[\steps] ?? { this.stepNamesFor(spec) } } { [] };

    knob = RotoKnob(
      setup: index,
      control: controlIndex,
      controlMode: \cc7,
      channel: channel,
      param: ccOffset + controlIndex,
      name: (opts[\name] ?? key).asString,
      colour: opts[\colour] ?? 0,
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
    spec = (opts[\spec] ?? { ControlSpec(0, 1, step: 1) }).asSpec;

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
      setup: index,
      control: controlIndex,
      controlMode: \cc7,
      channel: channel,
      param: switchCcOffset + controlIndex,
      name: (opts[\name] ?? key).asString,
      colour: opts[\colour] ?? 0,
      ledOnColour: opts[\ledOnColour],   // nil -> RotoSwitch default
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

    if ((numSteps.isNil.not) and: {numSteps > maxNumSteps}) {
      Error("At % num steps, this exceeds the max steps of %".format(numSteps, maxNumSteps)).throw;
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

  listen { |argHandler|
    handler = argHandler;
    this.params.do(_.listen(handler));
  }

  unlisten {
    this.params.do(_.unlisten);
    handler = nil;
  }

  // Back to spec defaults, see RotoParam.reset
  reset {
    this.params.do(_.reset);
  }

  // Moves the controls on the device to their current values, see RotoParam.sendToDevice
  sendToDevice {
    this.params.do(_.sendToDevice);
  }

  free {
    this.params.do(_.free);
    handler = nil;
  }
}

// One spec on one knob or switch. Holds the last raw (0.0-1.0) value and a bus with the mapped value.
// Pbind(\cutoff, param) and Synth(\x, [\cutoff, param]) both work directly.
RotoParam {
  var <key, <spec, <config; // config is a RotoKnob or RotoSwitch
  var <raw; // last received 0.0-1.0 value, nil until the control is touched
  var <bus; // mapped value, on Server.default. Replaced on every server boot, see allocBus
  var <>action; // { |value, param| }, called with the mapped value on every change
  var handler, handlerAction, bootAction;

  *new { |key, spec, config|
    ^super.new.init(key, spec, config);
  }

  init { |argKey, argSpec, argConfig|
    key = argKey;
    spec = argSpec;
    config = argConfig;
    this.allocBus;
    bootAction = { this.allocBus; };
    ServerBoot.add(bootAction, Server.default);
  }

  // The server resets its bus allocator and bus values on boot, so the old index may be given
  // to something else. Allocate a fresh bus and restore the current value.
  // The old bus isn't freed, as its index now belongs to the new allocator.
  allocBus {
    bus = Bus.control(Server.default, 1);
    bus.set(this.value);
  }

  isKnob { ^config.isKindOf(RotoKnob); }

  isSwitch { ^config.isKindOf(RotoSwitch); }

  channel { ^config.channel; }

  cc { ^config.param }

  // Mapped value; spec.default until the control is touched
  value {
    ^if (raw.isNil) { spec.default } { spec.map(raw) };
  }

  listen { |argHandler|
    this.unlisten;
    handler = argHandler;
    raw = handler.getValueForControl(this.channel, this.cc) !? { |val| this.snap(val) };
    handlerAction = { |val|
      raw = this.snap(val);
      bus.set(this.value);
      action.value(this.value, this);
    };
    handler.addAction(this.channel, this.cc, handlerAction);
    bus.set(this.value);
  }

  unlisten {
    if (handler.notNil) {
      handler.removeAction(this.channel, this.cc, handlerAction);
      handler = nil;
    };
  }

  // Forget the last received value, so value is spec.default again until the control is touched.
  // Doesn't move the control on the device, see sendToDevice
  reset {
    raw = nil;
    handler !? { handler.storeValue(this.channel, this.cc, nil) };
    bus.set(this.value);
  }

  // Moves the control on the device to raw, or spec.default if untouched. Needs to be listening.
  // Push switches are skipped: they only send.
  sendToDevice {
    if (handler.isNil or: { this.isSwitch and: { config.hapticMode == \push } }) { ^this };
    handler.sendValue(this.channel, this.cc, raw ?? { spec.unmap(spec.default) });
  }

  // 7-bit CC has no exact centre: the centre indent sends 64, which is 64/127 not 0.5
  snap { |val|
    if ((config.hapticMode == \centerIndent) and: { (val * 127).round == 64 }) { ^0.5 };
    ^val;
  }

  kr { ^bus.kr }

  asMap { ^bus.asMap }

  asControlInput { ^this.asMap; }

  asStream { ^Routine { loop { this.value.yield; } } }

  asPattern { ^Pfunc { this.value; } }

  free {
    this.unlisten;
    ServerBoot.remove(bootAction, Server.default);
    bus.free;
  }

  printOn { |stream|
    stream << this.class.name << "(" << key << ": " << this.value << ")";
  }
}
