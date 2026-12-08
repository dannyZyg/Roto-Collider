RotoSwitch {
  const max14Bit = 16383;
  const max7Bit = 127;
  const defaultLedOnColour = 5;
  const defaultLedOffColour = 77;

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
  var <>ledOnColour;
  var <>ledOffColour;
  var <>hapticMode;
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
      ledOnColour,
      ledOffColour,
      hapticMode,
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
      ledOnColour: ledOnColour,
      ledOffColour: ledOffColour,
      hapticMode: hapticMode,
      steps: steps
    );
    ^super.new.init(args)
  }

  // Per-haptic-mode constructors: same as *new, but only taking the args that apply to that mode

  *push {
    |
      setup, control, controlMode, channel, param, nrpnAddress, minValue, maxValue,
      name, colour, ledOnColour, ledOffColour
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
      ledOnColour: ledOnColour,
      ledOffColour: ledOffColour,
      hapticMode: \push
    );
  }

  *toggle {
    |
      setup, control, controlMode, channel, param, nrpnAddress, minValue, maxValue,
      name, colour, ledOnColour, ledOffColour, steps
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
      ledOnColour: ledOnColour,
      ledOffColour: ledOffColour,
      hapticMode: \toggle,
      steps: steps
    );
  }

  // init method remains the same, expecting an Event
  init { |args|
    var allArgs = ();
    this.logger = RotoLogger.getInstance();

    // Ensure args is an Event and fill out missing keys with default values
    allArgs = this.prProvideDefaultArgs(args.asEvent);

    this.prValidateOptions(allArgs);

    setup            = allArgs.at(\setup);
    control          = allArgs.at(\control);
    controlMode      = allArgs.at(\controlMode);
    channel          = allArgs.at(\channel);
    param            = allArgs.at(\param);
    nrpnAddress      = allArgs.at(\nrpnAddress);
    minValue         = allArgs.at(\minValue);
    maxValue         = allArgs.at(\maxValue);
    name             = allArgs.at(\name);
    colour           = allArgs.at(\colour);
    ledOnColour      = allArgs.at(\ledOnColour);
    ledOffColour     = allArgs.at(\ledOffColour);
    hapticMode       = allArgs.at(\hapticMode);
    steps            = allArgs.at(\steps);

    ^this;
  }

  prProvideDefaultArgs { |args|
    var allArgs = ();
    allArgs[\setup]        = args.at(\setup)        ?? 0;
    allArgs[\control]      = args.at(\control)      ?? 0;
    allArgs[\controlMode]  = args.at(\controlMode)  ?? \cc7;
    allArgs[\channel]      = args.at(\channel)      ?? 1;
    allArgs[\param]        = args.at(\param)        ?? 0;
    allArgs[\nrpnAddress]  = args.at(\nrpnAddress)  ?? 0;
    allArgs[\minValue]     = args.at(\minValue)     ?? 0;
    allArgs[\maxValue]     = args.at(\maxValue)     ?? { if(ControlMode.is14Bit(args.at(\controlMode))) { max14Bit } { max7Bit } };
    allArgs[\name]         = args.at(\name)         ?? "";
    allArgs[\colour]       = args.at(\colour)       ?? 0;
    allArgs[\ledOnColour]  = args.at(\ledOnColour)  ?? defaultLedOnColour;
    allArgs[\ledOffColour] = args.at(\ledOffColour) ?? defaultLedOffColour;
    allArgs[\hapticMode]   = args.at(\hapticMode)   ?? \push;
    allArgs[\steps]        = args.at(\steps)        ?? [];

    ^allArgs;
  }

  prValidateOptions { |eventArgs|
    var validArgs = [
      \setup, \control, \controlMode, \channel, \param, \nrpnAddress, \minValue,
      \maxValue, \name, \colour, \ledOnColour, \ledOffColour, \hapticMode, \steps
    ];

    if (eventArgs.class != Event) { Error("prValidateOptions input must be an Event() ")};

    eventArgs.keys.do({ |key|
      if (validArgs.includes(key).not) {
        RotoLogger.getInstance.logWarn(
          "An invalid event key % was provided for RotoSwitch".format(key)
        )
      }
    });

    ControlMode.validate(eventArgs.at(\controlMode), "RotoSwitch.new: controlMode");
    RotoSwitchHapticMode.validate(eventArgs.at(\hapticMode), "RotoSwitch.new: hapticMode");

    if ((eventArgs.at(\setup) < 0) or: (eventArgs.at(\setup) > 63)) {
      this.logger.logError("RotoSwitch.new: setup must be between 0 and 63 (inclusive).");
    };

    if ((eventArgs.at(\control) < 0) or: (eventArgs.at(\control) > 31)) {
      this.logger.logError("RotoSwitch.new: control must be between 0 and 31 (inclusive).");
    };

    if ((eventArgs.at(\channel)) < 1 or: (eventArgs.at(\channel) > 16)) {
      this.logger.logError("RotoSwitch.new: channel must be between 1 and 16 (inclusive).");
    };

    if ((ControlMode.isCC(eventArgs.at(\controlMode))) and: (eventArgs.at(\nrpnAddress) != 0)) {
      this.logger.logError(
        "RotoSwitch.new: If controlMode is \\cc7 or \\cc14, nrpnAddress must be 0."
      );
    };

    if (
      (
        (eventArgs.at(\controlMode) == \programChange) or: (eventArgs.at(\controlMode) == \note)
      )
      and: (eventArgs.at(\nrpnAddress) != 0)
    ) {
      this.logger.logError(
        "RotoSwitch.new: nrpnAddress is not applicable for programChange or note modes."
      );
    };

    if (ControlMode.is14Bit(eventArgs.at(\controlMode)).not) {
      if ((eventArgs.at(\minValue) < 0) or: (eventArgs.at(\minValue) > max7Bit)) {
        this.logger.logError(
          "RotoSwitch.new: minValue must be between 0 and " ++ max7Bit ++ " (inclusive)."
        );
      };

      if ((eventArgs.at(\maxValue) < 0) or: (eventArgs.at(\maxValue) > max7Bit)) {
        this.logger.logError(
          "RotoSwitch.new: maxValue must be between 0 and " ++ max7Bit ++ " (inclusive)."
        );
      };
    };

    if (ControlMode.is14Bit(eventArgs.at(\controlMode))) {
      if ((eventArgs.at(\minValue) < 0) or: (eventArgs.at(\minValue) > max14Bit)) {
        this.logger.logError(
          "RotoSwitch.new: minValue must be between 0 and " ++ max14Bit ++ " (inclusive)."
        );
      };

      if ((eventArgs.at(\maxValue) < 0) or: (eventArgs.at(\maxValue) > max14Bit)) {
        this.logger.logError(
          "RotoSwitch.new: maxValue must be between 0 and " ++ max14Bit ++ " (inclusive)."
        );
      };
    };

    if ((eventArgs.at(\steps) != []) and: (eventArgs.at(\hapticMode) != \toggle)) {
      this.logger.logError("RotoSwitch.new: Steps can only be provided for hapticMode \\toggle");
    };

    if (eventArgs.at(\hapticMode) == \toggle) {
      // HS: 00 for a plain two-position toggle with no steps, otherwise 02-10
      if ((eventArgs.at(\steps).size == 1) or: (eventArgs.at(\steps).size > 16)) {
        this.logger.logError(
          "RotoSwitch.new: hapticMode \\toggle takes either no steps or 2 to 16"
        );
      };

      eventArgs.at(\steps).do { |name, i|
        if (name.isKindOf(String).not) {
          this.logger.logError(
            "RotoSwitch.new: All steps must be strings (element at control " ++ i.asString ++ " is not a string)."
          );
        };
      };
    };

    if ((eventArgs.at(\colour) < 0) or: (eventArgs.at(\colour) > 82)) {
      this.logger.logError("colour must be between 0 and 82");
    };

    if ((eventArgs.at(\ledOnColour) < 0) or: (eventArgs.at(\ledOnColour) > 82)) {
      this.logger.logError("ledOnColour must be between 0 and 82");
    };

    if ((eventArgs.at(\ledOffColour) < 0) or: (eventArgs.at(\ledOffColour) > 82)) {
      this.logger.logError("ledOffColour must be between 0 and 82");
    };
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

  stepsToBytes {
    // Concatonates all of the haptic name steps as truncated ASCII arrays
    var bytes = List.new();

    this.steps.do { |name|
      bytes = bytes ++ name.toNullTerminatedASCIIArray();
    };

    ^ bytes;
  }

  createMessage {
    // 3.8 SET SWITCH CONTROL CONFIG: 08
    // 5A 02 08 <CL:2 SI CI CM CC CP NA:2 MN:2 MX:2 CN:0D CS LN LF HM HS SN:HS*0D>
    // CL = Command data length, MSB followed by LSB = 001D + (HS * 0D)
    // SI = Setup index: 00 – 3F
    // CI = Control index: 00 – 1F
    // CM = Control Mode: CC-7BIT (00), CC-14BIT (01), NRPN-7BIT (02), NRPN-14-BIT (03), PROGRAM CHANGE (04), NOTE (05)
    // CC = Control channel: 01 - 10
    // CP = Control Mode is CC: Control param
    // Control Mode is NRPN: Unused, set to FF
    // Control Mode is PROGRAM CHANGE: Program number
    // Control Mode is NOTE: Note value
    // NA = Control Mode is NRPN: NRPN address
    // Control Mode is PROGRAM CHANGE: Bank select if required, set to FFFF if not
    // All other Control Modes this is unused, set to 0000
    // MN = Min value, set the MSB to 00 for 7-BIT mode
    // MX = Max value, set the MSB to 00 for 7-BIT mode
    // CN = Control name: 0D-byte NULL terminated ASCII string, padded with 00s if needed
    // CS = Colour scheme: 00 - 52
    // LN = LED ON colour: 00 - 52
    // LF = LED OFF colour: 00 - 52
    // HM = Haptic mode: PUSH (00), TOGGLE (01)
    // HS = Haptic steps: 00 or 02 – 10, set to 00 if a normal two position switch with no haptic strings
    // SN = An array of HS x 0D-byte NULL terminated ASCII strings, each string padded with 00s if needed

    var message = List.new;
    var start = [90, 2, 8];
    var cl, si, ci, cm, cc, cp, na, mn, mx, cn, cs, ln, lf, hm, hs, sn;

    hs = this.steps.size;
    cl = this.prGetMSB_LSB(29 + (hs * 13));

    si = this.setup;
    ci = this.control;

    cm = ControlMode.toCode(this.controlMode);
    cc = this.channel;
    cp = if (ControlMode.isNRPN(controlMode)) { 255 } { this.param };

    na = if (ControlMode.isNRPN(controlMode)) {
      this.prGetMSB_LSB(this.nrpnAddress)
    } {
      if (controlMode == \programChange) {
        [255, 255] // FFFF if no bank select
      } {
        [0, 0]
      }
    };
    mn = if (ControlMode.is7Bit(controlMode)) {[0, this.minValue]} {this.prGetMSB_LSB(this.minValue)};
    mx = if (ControlMode.is7Bit(controlMode)) {[0, this.maxValue]} {this.prGetMSB_LSB(this.maxValue)};
    cn = this.name.toNullTerminatedASCIIArray();

    cs = this.colour;
    ln = this.ledOnColour;
    lf = this.ledOffColour;
    hm = RotoSwitchHapticMode.toCode(this.hapticMode);

    sn = if (this.hapticMode == \toggle) { this.stepsToBytes() } { [] };

    // Combine all the elements, both lists and individual values can be joined
    message = start ++ cl ++ [si, ci, cm, cc, cp] ++ na ++ mn ++ mx ++ cn ++ [cs, ln, lf, hm, hs] ++ sn;

    ^ message;
  }
}
