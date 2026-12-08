RotoKnob {
  classvar <>defaultControlMode = \cc7;

  const kMax14Bit = 16383;
  const kMax7Bit = 127;

  var <>setup;
  var <>control;
  var <>controlMode;
  var <>channel;
  var <>param;
  var <>nrpnAddress;
  var <>minValue;
  var <>maxValue;
  var <>name;
  var <>colour;
  var <>hapticMode;
  var <>indentPosition1;
  var <>indentPosition2;
  var <>steps;
  var <>logger;

  // *new method with explicit arguments and default values
  *new {
    |
      setup,
      control,
      controlMode,
      channel,
      param,
      nrpnAddress,
      minValue,
      maxValue,
      name,
      colour,
      hapticMode,
      indentPosition1,
      indentPosition2,
      steps
      |
    // Create an Event from the passed arguments
    var args = (
      setup: setup,
      control: control,
      controlMode: controlMode,
      channel: channel,
      param: param,
      nrpnAddress: nrpnAddress,
      minValue: minValue,
      maxValue: maxValue,
      name: name,
      colour: colour,
      hapticMode: hapticMode,
      indentPosition1: indentPosition1,
      indentPosition2: indentPosition2,
      steps: steps
    );
    ^super.new.init(args)
  }

  // Per-haptic-mode constructors: same as *new, but only taking the args that apply to that mode

  *knob {
    |
      setup, control, controlMode, channel, param, nrpnAddress, minValue, maxValue,
      name, colour, indentPosition1, indentPosition2
      |
    ^this.new(
      setup: setup,
      control: control,
      controlMode: controlMode,
      channel: channel,
      param: param,
      nrpnAddress: nrpnAddress,
      minValue: minValue,
      maxValue: maxValue,
      name: name,
      colour: colour,
      hapticMode: \knob,
      indentPosition1: indentPosition1,
      indentPosition2: indentPosition2
    );
  }

  *step {
    |
      setup, control, controlMode, channel, param, nrpnAddress, minValue, maxValue,
      name, colour, steps
      |
    ^this.new(
      setup: setup,
      control: control,
      controlMode: controlMode,
      channel: channel,
      param: param,
      nrpnAddress: nrpnAddress,
      minValue: minValue,
      maxValue: maxValue,
      name: name,
      colour: colour,
      hapticMode: \step,
      steps: steps
    );
  }

  // Indents are fixed at 64 (centre), see prDefaultIndentPosition
  *centerIndent {
    |
      setup, control, controlMode, channel, param, nrpnAddress, minValue, maxValue,
      name, colour
      |
    ^this.new(
      setup: setup,
      control: control,
      controlMode: controlMode,
      channel: channel,
      param: param,
      nrpnAddress: nrpnAddress,
      minValue: minValue,
      maxValue: maxValue,
      name: name,
      colour: colour,
      hapticMode: \centerIndent
    );
  }

  // init method remains the same, expecting an Event
  init { |args|
    var allArgs = ();
    logger = RotoLogger.getInstance();

    // Ensure args is an Event and fill out missing keys with default values
    allArgs = this.prProvideDefaultArgs(args.asEvent);

    this.prValidateOptions(allArgs);

    setup            = args.at(\setup)            ?? 0;
    control          = args.at(\control)          ?? 0;
    controlMode      = args.at(\controlMode)      ?? defaultControlMode;
    channel          = args.at(\channel)          ?? 1;
    param            = args.at(\param)            ?? 0;
    nrpnAddress      = args.at(\nrpnAddress)      ?? 0;
    minValue         = args.at(\minValue)         ?? 0;
    maxValue         = args.at(\maxValue)         ?? { if(ControlMode.is14Bit(controlMode)) { kMax14Bit } { kMax7Bit } };
    name             = args.at(\name)             ?? "";
    colour           = args.at(\colour)           ?? 0;
    hapticMode       = args.at(\hapticMode)       ?? \knob;
    // ROTO-SETUP stores centre-indent knobs with both indents at 64 (0x40) rather than unused (0xFF)
    indentPosition1  = args.at(\indentPosition1)  ?? { this.prDefaultIndentPosition };
    indentPosition2  = args.at(\indentPosition2)  ?? { this.prDefaultIndentPosition };
    steps            = args.at(\steps)            ?? [];

    ^this;
  }

  prProvideDefaultArgs { |args|
    var allArgs = ();

    allArgs[\setup]            = args.at(\setup)            ?? 0;
    allArgs[\control]          = args.at(\control)          ?? 0;
    allArgs[\controlMode]      = args.at(\controlMode)      ?? defaultControlMode;
    allArgs[\channel]          = args.at(\channel)          ?? 1;
    allArgs[\param]            = args.at(\param)            ?? 0;
    allArgs[\nrpnAddress]      = args.at(\nrpnAddress)      ?? 0;
    allArgs[\minValue]         = args.at(\minValue)         ?? 0;
    allArgs[\maxValue]         = args.at(\maxValue)         ?? {
      if(ControlMode.is14Bit(args.at(\controlMode))) { kMax14Bit } { kMax7Bit }
    };
    allArgs[\name]             = args.at(\name)             ?? "";
    allArgs[\colour]           = args.at(\colour)           ?? 0;
    allArgs[\hapticMode]       = args.at(\hapticMode)       ?? \knob;
    allArgs[\indentPosition1]  = args.at(\indentPosition1)  ?? { this.prDefaultIndentPosition };
    allArgs[\indentPosition2]  = args.at(\indentPosition2)  ?? { this.prDefaultIndentPosition };
    allArgs[\steps]            = args.at(\steps)            ?? [];

    ^allArgs;
  }

  prValidateOptions { |eventArgs|
    ControlMode.validate(eventArgs.at(\controlMode), "RotoKnob.new: controlMode");
    RotoKnobHapticMode.validate(eventArgs.at(\hapticMode), "RotoKnob.new: hapticMode");

    if ((eventArgs.at(\setup) < 0) or: (eventArgs.at(\setup) > 63)) {
      this.logger.logError("RotoKnob.new: setup must be between 0 and 63 (inclusive).");
    };

    if ((eventArgs.at(\control) < 0) or: (eventArgs.at(\control) > 31)) {
      this.logger.logError("RotoKnob.new: control must be between 0 and 31 (inclusive).");
    };

    if ((eventArgs.at(\channel)) < 1 or: (eventArgs.at(\channel) > 16)) {
      this.logger.logError("RotoKnob.new: channel must be between 1 and 16 (inclusive).");
    };

    if ((ControlMode.isCC(eventArgs.at(\controlMode))) and: (eventArgs.at(\nrpnAddress) != 0)) {
      this.logger.logError(
        "RotoKnob.new: If controlMode is \\cc7 or \\cc14, nrpnAddress must be 0."
      );
    };

    if (ControlMode.is7Bit(eventArgs.at(\controlMode))) {
      if ((eventArgs.at(\minValue) < 0) or: (eventArgs.at(\minValue) > kMax7Bit)) {
        this.logger.logError(
          "RotoKnob.new: minValue must be between 0 and " ++ kMax7Bit ++ " (inclusive)."
        );
      };

      if ((eventArgs.at(\maxValue) < 0) or: (eventArgs.at(\maxValue) > kMax7Bit)) {
        this.logger.logError(
          "RotoKnob.new: maxValue must be between 0 and " ++ kMax7Bit ++ " (inclusive)."
        );
      };
    };

    if (ControlMode.is14Bit(eventArgs.at(\controlMode))) {
      if ((eventArgs.at(\minValue) < 0) or: (eventArgs.at(\minValue) > kMax14Bit)) {
        this.logger.logError(
          "RotoKnob.new: minValue must be between 0 and " ++ kMax14Bit ++ " (inclusive)."
        );
      };

      if ((eventArgs.at(\maxValue) < 0) or: (eventArgs.at(\maxValue) > kMax14Bit)) {
        this.logger.logError(
          "RotoKnob.new: maxValue must be between 0 and " ++ kMax14Bit ++ " (inclusive)."
        );
      };
    };

    if (eventArgs.at(\hapticMode) == \step) {
      if ((eventArgs.at(\indentPosition1) != 255) or: (eventArgs.at(\indentPosition2) != 255)) {
        this.logger.logError(
          "RotoKnob.new: Do not provide indent position values for hapticMode \\step"
        );
      };
    } {
      if (
        (eventArgs.at(\indentPosition1) != 255) and: ((eventArgs.at(\indentPosition1) < 0) or: (eventArgs.at(
          \indentPosition1
        ) > kMax7Bit))
      ) {
        this.logger.logError("RotoKnob.new: indentPosition1 must be between 0 and 127 (inclusive)");
      };
      if (
        (eventArgs.at(\indentPosition2) != 255) and: ((eventArgs.at(\indentPosition2) < 0) or: (eventArgs.at(
          \indentPosition2
        ) > kMax7Bit))
      ) {
        this.logger.logError("RotoKnob.new: indentPosition2 must be between 0 and 127 (inclusive)");
      };
    };

    if ((eventArgs.at(\steps) != []) and: (eventArgs.at(\hapticMode) != \step)) {
        this.logger.logError("RotoKnob.new: Steps can only be provided for hapticMode \\step");
    };

    if (eventArgs.at(\hapticMode) == \step) {
      if (eventArgs.at(\steps).size < 2) {
        this.logger.logError(
          "RotoKnob.new: You must provide at least 2 steps for hapticMode \\step"
        );
      };
      if (eventArgs.at(\steps).size > 16) {
        this.logger.logError(
          "RotoKnob.new: You must provide no more than 16 steps for hapticMode \\step"
        );
      };

      eventArgs.at(\steps).do { |name, i|
        if (name.isKindOf(String).not) {
          this.logger.logError(
            "RotoKnob.new: All steps must be strings (element at control " ++ i.asString ++ " is not a string)."
          );
        };
      };
    };

    if ((eventArgs.at(\colour) < 0) or: (eventArgs.at(\colour) > 82)) {
      this.logger.logError("colour must be between 0 and 82");
    };
  }

  prDefaultIndentPosition {
    // 64 = centre of the 0-127 range; 255 = unused
    ^if (hapticMode == \centerIndent) { 64 } { 255 };
  }

  prGetMSB_LSB {
    arg value;
    var msb, lsb;
    // Ensure the input is an integer and within a reasonable range if desired
    // For 16-bit values, the range is 0 to 65535 (2^16 - 1)
    if (value.isKindOf(Integer).not) {
      this.logger.logError("Input must be an Integer.");
    };
    if (value < 0 or: value > 65535) {
      // You might want to clamp or throw a different error depending on your needs
      // For this example, we'll throw an error for out-of-range values
      this.logger.logError("Value must be between 0 and 65535 for 16-bit MSB/LSB extraction.");
    };

    // Calculate MSB (Most Significant Byte)
    // Shift right by 8 bits to get the upper byte
    // Then use bitwise AND with 0xFF (255) to ensure it's only 8 bits,
    // though the shift already isolates it for positive numbers.
    msb = value >> 8; // Unsigned right shift

    // Calculate LSB (Least Significant Byte)
    // Use bitwise AND with 0xFF (255) to mask out all but the lower 8 bits
    lsb = value & 0xFF;

    // Return them as an Array
    ^ [msb, lsb];
  }

  prStepsToBytes {
    // Concatonates all of the haptic name steps as truncated ASCII arrays
    var bytes = List.new();

    this.steps.do { |name|
      bytes = bytes ++ name.toNullTerminatedASCIIArray();
    };

    ^ bytes;
  }

  createMessage {
    // 3.7 SET KNOB CONTROL CONFIG: 07
    // 5A 02 07 <CL:2 SI CI CM CC CP NA:2 MN:2 MX:2 CN:0D CS HM IP1 IP2 HS SN:HS*0D>
    // CL = Command data length, MSB followed by LSB = 001D + (HS * 0D)
    // SI = Setup control: 00 – 3F
    // CI = Control control: 00 – 1F
    // CM = Control Mode: CC-7BIT (00), CC-14BIT (01), NRPN-7BIT (02), NRPN-14-BIT (03)
    // CC = Control channel: 01 - 10
    // CP = Control param
    // NA = Control Mode is NRPN: NRPN address
    // All other Control Modes this is unused, set to 0000
    // MN = Min value, set the MSB to 00 for 7-BIT control mode
    // MX = Max value, set the MSB to 00 for 7-BIT control mode
    // CN = Control name: 0D-byte NULL terminated ASCII string, padded with 00s if needed
    // CS = CS = Colour scheme: 00 - 52
    // HM = Haptic Mode: KNOB_300 (00), KNOB_N_STEP (01), KNOB_300_CENTRE_INDENT (02)
    // IP1 = Indent position 1: 00 – 7F, FF if unused, only applies for KNOB_300
    // IP2 = Indent position 2: 00 – 7F, FF if unused, only applies for KNOB_300
    // HS = Haptic steps: 02 - 10, only applies for KNOB_N_STEP
    // SN = An array of HS x 0D-byte NULL terminated ASCII strings, each string padded with 00s if needed

    var message = List.new;
    var start = [90, 2, 7];
    var cl, si, ci, cm, cc, cp, na, mn, mx, cn, cs, hm, ip1, ip2, hs, sn;

    cl = this.prGetMSB_LSB(29 + (this.steps.size * 13));

    si = this.setup;
    ci = this.control;

    cm = ControlMode.toCode(this.controlMode);
    cc = this.channel;
    cp = this.param;

    na = if (ControlMode.isNRPN(controlMode)) {this.prGetMSB_LSB(this.nrpnAddress)} {[0, 0]};
    mn = if (ControlMode.is7Bit(controlMode)) {[0, this.minValue]} {this.prGetMSB_LSB(this.minValue)};
    mx = if (ControlMode.is7Bit(controlMode)) {[0, this.maxValue]} {this.prGetMSB_LSB(this.maxValue)};
    cn = this.name.toNullTerminatedASCIIArray();

    cs = this.colour;
    hm = RotoKnobHapticMode.toCode(this.hapticMode);
    ip1 = this.indentPosition1;
    ip2 = this.indentPosition2;

    hs = this.steps.size;
    sn = if (this.hapticMode == \step) { this.prStepsToBytes() } { [] };

    // Combine all the elements, both lists and individual values can be joined
    message = start ++ cl ++ [si, ci, cm, cc, cp] ++ na ++ mn ++ mx ++ cn ++ [cs, hm, ip1, ip2, hs] ++ sn;

    ^ message;
  }
}
