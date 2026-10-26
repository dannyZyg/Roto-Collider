RotoSwitch {
    const max14Bit = 16383;
    const max7Bit = 127;

    var <>setup, <>control, <>controlMode, <>channel;
    var <>param, <>nrpnAddress, <>minValue, <>maxValue;
    var <>name, <>colour, <>ledOnColour, <>ledOffColour, <>hapticMode;
    var <>hapticStepNames;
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
        hapticStepNames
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
            hapticStepNames: hapticStepNames
        );
        ^super.new.init(args)
    }

    // init method remains the same, expecting an Event
    init { |args|
        this.logger = RotoLogger.getInstance();

        // Ensure args is an Event (this line is still useful as a safeguard
        // if init is ever called directly with something other than an Event)
        args = args.asEvent;

        setup            = args.at(\setup)            ?? 0;
        control          = args.at(\control)          ?? 0;
        controlMode      = args.at(\controlMode)      ?? ControlMode.cc7Bit;
        channel          = args.at(\channel)          ?? 1;
        param            = args.at(\param)            ?? 0;
        nrpnAddress      = args.at(\nrpnAddress)      ?? 0;
        minValue         = args.at(\minValue)         ?? 0;
        maxValue         = args.at(\maxValue)         ?? max7Bit;
        name             = args.at(\name)             ?? "";
        colour           = args.at(\colour)           ?? 0;
        ledOnColour      = args.at(\ledOnColour)      ?? 0;
        ledOffColour     = args.at(\ledOffColour)     ?? 0;
        hapticMode       = args.at(\hapticMode)       ?? RotoSwitchHapticMode.push;
        hapticStepNames  = args.at(\hapticStepNames)  ?? [];

        // Validation
        if ((setup < 0) or: (setup > 63)) {
            this.logger.logError("RotoSwitch.new: setup must be between 0 and 63 (inclusive).");
        };

        if ((control < 0) or: (control > 31)) {
            this.logger.logError("RotoSwitch.new: control must be between 0 and 31 (inclusive).");
        };

        if ((channel) < 1 or: (channel > 16)) {
            this.logger.logError("RotoSwitch.new: channel must be between 1 and 16 (inclusive).");
        };

        if ((controlMode < ControlMode.cc7Bit) or: (controlMode > ControlMode.note)) {
            this.logger.logError("RotoSwitch.new: ControlMode must be between 0 and 5 (inclusive) - see ControlMode class");
        };

        if ((ControlMode.isCC(controlMode)) and: (nrpnAddress != 0)) {
            this.logger.logError("RotoSwitch.new: If controlMode is cc7Bit or cc14Bit, nrpnAddress must be 0.");
        };

        if ((ControlMode.isNRPN(controlMode)) and: ((controlMode == ControlMode.programChange) or: (controlMode == ControlMode.note))) {
            this.logger.logError("RotoSwitch.new: nrpnAddress is not applicable for programChange or note modes.");
        };

        if (ControlMode.is7Bit(controlMode)) {
            if ((minValue < 0) or: (minValue > max7Bit)) {
                this.logger.logError("RotoSwitch.new: minValue must be between 0 and " ++ max7Bit ++ " (inclusive).");
            };

            if ((maxValue < 0) or: (maxValue > max7Bit)) {
                this.logger.logError("RotoSwitch.new: maxValue must be between 0 and " ++ max7Bit ++ " (inclusive).");
            };
        };

        if (ControlMode.is14Bit(controlMode)) {
            if ((minValue < 0) or: (minValue > max14Bit)) {
                this.logger.logError("RotoSwitch.new: minValue must be between 0 and " ++ max14Bit ++ " (inclusive).");
            };

            if ((maxValue < 0) or: (maxValue > max14Bit)) {
                this.logger.logError("RotoSwitch.new: maxValue must be between 0 and " ++ max14Bit ++ " (inclusive).");
            };
        };

        if ((hapticStepNames != []) and: (hapticMode != RotoSwitchHapticMode.toggle)) {
            this.logger.logError("RotoSwitch.new: Haptic step names can only be provided for RotoSwitchHapticMode.toggle [" ++ RotoSwitchHapticMode.toggle ++ "]");
        };

        if ((hapticMode < RotoSwitchHapticMode.push) or: (hapticMode > RotoSwitchHapticMode.toggle)) {
            this.logger.logError("RotoSwitch.new: RotoSwitchHapticMode must be between 0 and 1 (inclusive) - see RotoSwitchHapticMode class");
        };

        if (hapticMode == RotoSwitchHapticMode.toggle) {
            if (hapticStepNames.size < 2) {
                this.logger.logError("RotoSwitch.new: You must provide at least 2 haptic step names for RotoSwitchHapticMode.toggle [" ++ RotoSwitchHapticMode.toggle ++ "]");
            };
            if (hapticStepNames.size > 16) {
                this.logger.logError("RotoSwitch.new: You must provide no more than 16 haptic step names for RotoSwitchHapticMode.toggle [" ++ RotoSwitchHapticMode.toggle ++ "]");
            };

            hapticStepNames.do { |name, i|
                if (name.isKindOf(String).not) {
                    this.logger.logError("RotoSwitch.new: All hapticStepNames must be strings (element at control " ++ i.asString ++ " is not a string).");
                };
            };
        };

        if ((colour < 0) or: (colour > 82)) {
            this.logger.logError("colour must be between 0 and 82");
        };

        if ((ledOnColour < 0) or: (ledOnColour > 82)) {
            this.logger.logError("ledOnColour must be between 0 and 82");
        };

        if ((ledOffColour < 0) or: (ledOffColour > 82)) {
            this.logger.logError("ledOffColour must be between 0 and 82");
        };

        ^this;
    }

    getMSBLSB {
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

    hapticStepNamesToBytes {
        // Concatonates all of the haptic name steps as truncated ASCII arrays
        var bytes = List.new();

        this.hapticStepNames.do { |name|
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
        // CP = Control Mode is CC/NRPN: Control param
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

        hs = this.hapticStepNames.size;
        cl = this.getMSBLSB(29 + (hs * 13));

        si = this.setup;
        ci = this.control;

        cm = this.controlMode;
        cc = this.channel;
        cp = this.param;

        na = if (ControlMode.isNRPN(controlMode)) {
            this.getMSBLSB(this.nrpnAddress)
        } {
            if (controlMode == ControlMode.programChange) {
                [255, 255] // FFFF if no bank select
            } {
                [0, 0]
            }
        };
        mn = if (ControlMode.is7Bit(controlMode)) {[0, this.minValue]} {this.getMSBLSB(this.minValue)};
        mx = if (ControlMode.is7Bit(controlMode)) {[0, this.maxValue]} {this.getMSBLSB(this.maxValue)};
        cn = this.name.toNullTerminatedASCIIArray();

        cs = this.colour;
        ln = this.ledOnColour;
        lf = this.ledOffColour;
        hm = this.hapticMode;

        sn = if (this.hapticMode == RotoSwitchHapticMode.toggle) { this.hapticStepNamesToBytes() } { [] };

        // Combine all the elements, both lists and individual values can be joined
        message = start ++ cl ++ [si, ci, cm, cc, cp] ++ na ++ mn ++ mx ++ cn ++ [cs, ln, lf, hm, hs] ++ sn;

        ^ message;
    }
}
