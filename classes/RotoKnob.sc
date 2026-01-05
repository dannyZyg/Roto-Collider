RotoKnob {
    const max14Bit = 16383;
    const max7Bit = 127;

    var <>setupIndex, <>controlIndex, <>controlMode, <>controlChannel;
    var <>controlParam, <>nrpnAddress, <>minValue, <>maxValue;
    var <>controlName, <>colourScheme, <>hapticMode;
    var <>indentPosition1, <>indentPosition2, <>hapticStepNames;

    // *new method with explicit arguments and default values
    *new {
        |
        setupIndex,
        controlIndex,
        controlMode,
        controlChannel,
        controlParam,
        nrpnAddress,
        minValue,
        maxValue,
        controlName,
        colourScheme,
        hapticMode,
        indentPosition1,
        indentPosition2,
        hapticStepNames
        |
        // Create an Event from the passed arguments
        var args = (
            setupIndex: setupIndex,
            controlIndex: controlIndex,
            controlMode: controlMode,
            controlChannel: controlChannel,
            controlParam: controlParam,
            nrpnAddress: nrpnAddress,
            minValue: minValue,
            maxValue: maxValue,
            controlName: controlName,
            colourScheme: colourScheme,
            hapticMode: hapticMode,
            indentPosition1: indentPosition1,
            indentPosition2: indentPosition2,
            hapticStepNames: hapticStepNames
        );
        ^super.new.init(args)
    }

    // init method remains the same, expecting an Event
    init { |args|
        // Ensure args is an Event (this line is still useful as a safeguard
        // if init is ever called directly with something other than an Event)
        args = args.asEvent;

        setupIndex       = args.at(\setupIndex)       ?? 0;
        controlIndex     = args.at(\controlIndex)     ?? 0;
        controlMode      = args.at(\controlMode)      ?? ControlMode.cc7Bit;
        controlChannel   = args.at(\controlChannel)   ?? 1;
        controlParam     = args.at(\controlParam)     ?? 0;
        nrpnAddress      = args.at(\nrpnAddress)      ?? 0;
        minValue         = args.at(\minValue)         ?? 0;
        maxValue         = args.at(\maxValue)         ?? max7Bit;
        controlName      = args.at(\controlName)      ?? "";
        colourScheme      = args.at(\colourScheme)      ?? 0;
        hapticMode       = args.at(\hapticMode)       ?? HapticMode.knob300;
        indentPosition1  = args.at(\indentPosition1)  ?? 255;
        indentPosition2  = args.at(\indentPosition2)  ?? 255;
        hapticStepNames  = args.at(\hapticStepNames)  ?? [];

        // Validation
        if ((setupIndex < 0) or: (setupIndex > 63)) {
            Error("RotoKnob.new: setupIndex must be between 0 and 63 (inclusive).").throw;
        };

        if ((controlIndex < 0) or: (controlIndex > 31)) {
            Error("RotoKnob.new: controlIndex must be between 0 and 31 (inclusive).").throw;
        };

        if ((controlChannel) < 1 or: (controlChannel > 10)) {
            Error("RotoKnob.new: controlChannel must be between 1 and 10 (inclusive).").throw;
        };

        if ((controlMode < ControlMode.cc7Bit) or: (controlMode > ControlMode.nrpn14Bit)) {
            Error("RotoKnob.new: ControlMode must be between 0 and 3 (inclusive) - see ControlMode class").throw;
        };

        if ((ControlMode.isCC(controlMode)) and: (nrpnAddress != 0)) {
            Error("RotoKnob.new: If controlMode is cc7Bit or cc14Bit, nrpnAddress must be 0.").throw;
        };

        if (ControlMode.is7Bit(controlMode)) {
            if ((minValue < 0) or: (minValue > max7Bit)) {
                Error("RotoKnob.new: minValue must be between 0 and " ++ max7Bit ++ " (inclusive).").throw;
            };

            if ((maxValue < 0) or: (maxValue > max7Bit)) {
                Error("RotoKnob.new: maxValue must be between 0 and " ++ max7Bit ++ " (inclusive).").throw;
            };
        };

        if (ControlMode.is14Bit(controlMode)) {
            if ((minValue < 0) or: (minValue > max14Bit)) {
                Error("RotoKnob.new: minValue must be between 0 and " ++ max14Bit ++ " (inclusive).").throw;
            };

            if ((maxValue < 0) or: (maxValue > max14Bit)) {
                Error("RotoKnob.new: maxValue must be between 0 and " ++ max14Bit ++ " (inclusive).").throw;
            };
        };


        if (hapticMode != HapticMode.knob300) {
            if ((indentPosition1 != 255) or: (indentPosition2 != 255)) {
                Error("RotoKnob.new: Do not provide indent position values for modes other than HapticMode.knob300").throw;
            };
        };

        if (hapticMode == HapticMode.knob300) {
            if ((indentPosition1 != 255) and: ((indentPosition1 < 0) or: (indentPosition1 > max7Bit))) {
                Error("RotoKnob.new: indentPosition1 must be between 0 and 127 (inclusive)").throw;
            };
            if ((indentPosition2 != 255) and: ((indentPosition2 < 0) or: (indentPosition2 > max7Bit))) {
                Error("RotoKnob.new: indentPosition2 must be between 0 and 127 (inclusive)").throw;
            };
        };

        if ((hapticStepNames != []) and: (hapticMode != HapticMode.knobNStep)) {
            Error("RotoKnob.new: Haptic step names can only be provided for HapticMode.knobNStep").throw;
        };

        if ((hapticMode < HapticMode.knob300) or: (hapticMode > HapticMode.knob300CentreIndent)) {
            Error("RotoKnob.new: HapticMode must be between 0 and 2 (inclusive) - see HapticMode class").throw;
        };

        if (hapticMode == HapticMode.knobNStep) {
            if (hapticStepNames.size < 2) {
                Error("RotoKnob.new: You must provide at least 2 haptic step names for HapticMode.knobNStep").throw;
            };
            if (hapticStepNames.size > 10) {
                Error("RotoKnob.new: You must provide no more than 10 haptic step names for HapticMode.knobNStep").throw;
            };

            hapticStepNames.do { |name, i|
                if (name.isKindOf(String).not) {
                    Error("RotoKnob.new: All hapticStepNames must be strings (element at index " ++ i.asString ++ " is not a string).").throw;
                };
            };
        };

        if ((colourScheme < 0) or: (colourScheme > 82)) {
            Error("colourScheme must be between 0 and 82").throw;
        };

        ^this;
    }

    getMSBLSB {
        arg value;
        var msb, lsb;
        // Ensure the input is an integer and within a reasonable range if desired
        // For 16-bit values, the range is 0 to 65535 (2^16 - 1)
        if (value.isKindOf(Integer).not) {
            Error("Input must be an Integer.").throw;
        };
        if (value < 0 or: value > 65535) {
            // You might want to clamp or throw a different error depending on your needs
            // For this example, we'll throw an error for out-of-range values
            Error("Value must be between 0 and 65535 for 16-bit MSB/LSB extraction.").throw;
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
        // 3.7 SET KNOB CONTROL CONFIG: 07
        // 5A 02 07 <CL:2 SI CI CM CC CP NA:2 MN:2 MX:2 CN:0D CS HM IP1 IP2 HS SN:HS*0D>
        // CL = Command data length, MSB followed by LSB = 001D + (HS * 0D)
        // SI = Setup index: 00 – 3F
        // CI = Control index: 00 – 1F
        // CM = Control Mode: CC-7BIT (00), CC-14BIT (01), NRPN-7BIT (02), NRPN-14-BIT (03)
        // CC = Control channel: 01 - 10
        // CP = Control param
        // NA = Control Mode is NRPN: NRPN address
        // All other Control Modes this is unused, set to 0000
        // MN = Min value, set the MSB to 00 for 7-BIT mode
        // MX = Max value, set the MSB to 00 for 7-BIT mode
        // CN = Control name: 0D-byte NULL terminated ASCII string, padded with 00s if needed
        // CS = CS = Colour scheme: 00 - 52
        // HM = Haptic mode: KNOB_300 (00), KNOB_N_STEP (01), KNOB_300_CENTRE_INDENT (02)
        // IP1 = Indent position 1: 00 – 7F, FF if unused, only applies for KNOB_300
        // IP2 = Indent position 2: 00 – 7F, FF if unused, only applies for KNOB_300
        // HS = Haptic steps: 02 - 10, only applies for KNOB_N_STEP
        // SN = An array of HS x 0D-byte NULL terminated ASCII strings, each string padded with 00s if needed

        var message = List.new;
        var start = [90, 2, 7];
        var cl, si, ci, cm, cc, cp, na, mn, mx, cn, cs, hm, ip1, ip2, hs, sn;

        cl = this.getMSBLSB(29 + (this.hapticStepNames.size * 13));

        si = this.setupIndex;
        ci = this.controlIndex;

        cm = this.controlMode;
        cc = this.controlChannel;
        cp = this.controlParam;

        na = if (ControlMode.isNRPN(this.controlMode)) {this.getMSBLSB(this.nrpnAddress)} {[0, 0]};
        mn = if (ControlMode.is7Bit(controlMode)) {[0, this.minValue]} {this.getMSBLSB(this.minValue)};
        mx = if (ControlMode.is7Bit(controlMode)) {[0, this.maxValue]} {this.getMSBLSB(this.maxValue)};
        cn = this.controlName.toNullTerminatedASCIIArray();

        cs = this.colourScheme;
        hm = this.hapticMode;
        ip1 = this.indentPosition1;
        ip2 = this.indentPosition2;

        hs = this.hapticStepNames.size;
        sn = if (this.hapticMode == HapticMode.knobNStep) { this.hapticStepNamesToBytes() } { [] };

        // Combine all the elements, both lists and individual values can be joined
        message = start ++ cl ++ [si, ci, cm, cc, cp] ++ na ++ mn ++ mx ++ cn ++ [cs, hm, ip1, ip2, hs] ++ sn;

        ^ message;
    }
}
