RotoCommand {
    var <>name, <>code, <>message, <>responseDecoder;

    *new { |name = nil, code = nil, message = nil, responseDecoder = nil|
        ^super.newCopyArgs(name, code, message, responseDecoder)
    }
}

GenericResponseDecoder {
    var <>responseCode;
    var <>state;
    var <>receivedBytes;
    var <>numExpectedBytes;

    *new { |numExpectedBytes = 2|
        ^super.new.init(numExpectedBytes);
    }

    init { |numBytes = 2|
        receivedBytes = 0;
        numExpectedBytes = numBytes;
        state = \waiting;
    }

    next { |byte|
        receivedBytes = receivedBytes + 1;

        // 1. Check Header Byte
        if (receivedBytes == 1) {
            if (byte != 165) {
                ("PROTOCOL ERROR: Expected 165, got: " ++ byte).postln;
                state = \failed;
            };
        };

        // 2. Check Response Code
        if (receivedBytes == 2) {
            if (byte == 0) {
                // mark success if we aren't expecting more data
                if (numExpectedBytes == 2) { state = \success };
            } {
                ("FAILURE: Received Error Code: " ++ byte).postln;
                state = \failed;
            };
        };

        // 3. Process Data Bytes
        if (receivedBytes > 2 and: { receivedBytes <= numExpectedBytes }) {
            this.parseAdditionalByte(byte);
            // If this was the last expected byte, we are successful
            if (receivedBytes == numExpectedBytes) { state = \success };
        };

        // 4. Check for Completion & Yield
        // If state changed from \waiting, we yield the final result and stop
        if (state != \waiting) {
            // This is the final yield. The routine ends here.
            ^state;
        };

        ^state;
    }

    parseByte { |byte|
      // No-op - to override if command expects additional bytes in the response
    }
}

GetFirmwareVersionResponseDecoder : GenericResponseDecoder {
    var <vx, <vy, <vz, <gitCommit;

    *new {
        ^super.new(numExpectedBytes: 12);
    }

    init { |numBytes|
        super.init(numBytes);
        gitCommit = List.new;
    }

    parseAdditionalByte { |byte|
        case
        { receivedBytes == 3 } { vx = byte }
        { receivedBytes == 4 } { vy = byte }
        { receivedBytes == 5 } { vz = byte }
        { receivedBytes >= 6 } {
            gitCommit.add(byte);
            if (receivedBytes == numExpectedBytes) {
                ("FW Version: " ++ vx ++ "." ++ vy ++ "." ++ vz ++
                 " : (git commit) " ++ gitCommit.collect(_.asAscii).join).postln;
            };
        };
    }
}

RotoMode {
    const <midi = 0;
    const <plugin = 1;
    const <mix = 2;

    *getModeAsString {|mode|
        if (mode == this.midi) {
            ^"MIDI";
        };
        if (mode == this.plugin) {
            ^"PLUGIN";
        };
        if (mode == this.mix) {
            ^"MIX";
        };
    }
}

ControlMode {
    const <cc7Bit = 0;
    const <cc14Bit = 1;
    const <nrpn7Bit = 2;
    const <nrpn14Bit = 3;

    *isCC {
        arg val;

        if ((val == cc7Bit) or: (val == cc14Bit)) {^true};

        ^false;
    }

    *isNRPN {
        arg val;

        if ((val == nrpn7Bit) or: (val == nrpn14Bit)) {^true};

        ^false;
    }

    *is7Bit {
        arg val;

        if ((val == cc7Bit) or: (val == nrpn7Bit)) {^true};

        ^false;
    }
}

HapticMode {
    const <knob300 = 0;
    const <knobNStep = 1;
    const <knob300CentreIndent = 2;
}

SerialHandler {

    var <>writerRoutine;
    var <>readerRoutine;
    var <>serialPort;
    var <>port;
    var <>writeQueue;
    var <>activeCommand;
    var <>timeoutTime;

    *new { |portString|
        ^super.new.init(portString);
    }

    init { |portString|

        activeCommand = nil;
        timeoutTime = 0;

        writeQueue = List.new;
        port = portString.trim;

        if (port.isNil) {
            Error("You must provide a port. Select from: " ++ SerialPort.devices).throw;
        };

        writerRoutine = Routine {
            var timeoutDuration = 0.5; // Set a response timeout of 500ms (adjust as needed)
            var messageToSend;

            loop {
                // 1. Check for Command Completion/Timeout
                if (activeCommand.notNil and: { timeoutTime > 0 }) {
                    // We are waiting for a response; check if we've timed out
                    if (SystemClock.beats > timeoutTime) {
                        ("TIMEOUT: No response received for command <" ++ activeCommand.name ++ ">.").postln;

                        // Critical: The decoder Routine is now stuck. Reset it and the command state.
                        // activeCommand.responseDecoder.reset;
                        activeCommand = nil;
                        timeoutTime = 0;
                    };
                };

                // 2. Process the Write Queue
                if (activeCommand.isNil and: {writeQueue.notEmpty}) {

                    // Get the message from the front of the queue
                    activeCommand = writeQueue.removeAt(0);

                    // For now, flush the buffer of any old data before sending
                    this.flush;

                    // Convert message List to Int8Array for SerialPort
                    messageToSend = Int8Array.newFrom(activeCommand.message);

                    ("Sending command: " ++ "<" ++ activeCommand.name ++ " : " ++ activeCommand.code ++ ">").postln;

                    // Send the message
                    if (serialPort.notNil and: {serialPort.isOpen}) {
                        ("Sending (hex): " ++ messageToSend.collect ({|i| i.asHexString(2); }).join(" ")).postln;
                        serialPort.putAll(messageToSend);

                        // Set the timeout for the expected response
                        timeoutTime = SystemClock.beats + timeoutDuration;
                    } {
                        ("ERROR: Port not open, skipping command: " ++ activeCommand.name).postln;
                        activeCommand = nil; // Clear command to process the next one
                    };
                };

                // Yield frequently to allow the SystemClock to check timeout and process next item
                0.005.yield;
            };
        };

        readerRoutine = Routine {
            loop {
                var byte = serialPort.next; // next is non-blocking (returns nil if empty)

                if (byte.notNil) {
                    // Pass the byte to the active response decoder
                    ("Received byte: " ++ byte).postln;
                    this.handleIncomingByte(byte);
                };
                0.005.yield; // Very short yield to poll frequently
            };
        };

        ^this;
    }

    handleIncomingByte { |byte|
        var responseState;

        if (activeCommand.isNil) {
            ("WARNING: Received unsolicited byte (0x" ++ byte.asHexString ++ ")").postln;
            ^this;
        };

        // Pass the byte to the active command's response decoder
        responseState = activeCommand.responseDecoder.next(byte);

        // State machine logic for the response
        if (responseState == \success) {
            ("SUCCESS: Command <" ++ activeCommand.name ++ "> completed.").postln;
            activeCommand = nil; // Clear the active command
        };

        if (responseState == \failed) {
            ("FAILURE: Command <" ++ activeCommand.name ++ "> FAILED (Code: " ++ byte ++ ")").postln;
            activeCommand = nil; // Clear the active command
        };

        // The 'waiting' state does nothing; it just means the decoder needs more bytes.
        // It's up to the writerRoutine's timeout to stop it if it waits too long.
    }

    flush {
        "FLUSH".postln;
        // Drop all received bytes on the floor
        if (serialPort.notNil && serialPort.isOpen) {
            while { serialPort.next.notNil } { };
        };
    }

    start {
        this.serialPort = SerialPort.new(
          port: this.port,
          baudrate: 115200,
          databits: 8,
          stopbit: false, // false for 1 bit stop
          parity: nil,
        );

        // Verify if the port opened successfully
        if (this.serialPort.isOpen) {
            ("Serial port opened successfully: " ++ this.port).postln;
            this.writerRoutine.play(SystemClock);
            this.readerRoutine.play(SystemClock);
        } {
            ("ERROR: Failed to open serial port! Check name, permissions, or if it's in use.").postln;
            this.serialPort = nil;
        };

        // Set a doneAction for when the port closes
        this.serialPort.doneAction = { "RotoControl serial port got closed.".postln };
    }

    stop {
        if (serialPort.notNil) {
            serialPort.close;
            serialPort = nil;
        };
        if (writerRoutine.notNil && writerRoutine.isPlaying) {
            writerRoutine.stop;
            "RotoControl Writer Routine stopped.".postln;
        };
        if (readerRoutine.notNil && readerRoutine.isPlaying) {
            readerRoutine.stop;
            "RotoControl Reader Routine stopped.".postln;
        };
    }

    write { |rotoCommand|
        if (rotoCommand.class != RotoCommand) {
            ^("ERROR: argument is not an instance of RotoCommand").postln;
        };

        if (rotoCommand.message.isNil) {
            ^("ERROR: command message is not set").postln;
        };

        if (serialPort.notNil && serialPort.isOpen) {
            ("Adding command to write queue: " ++ rotoCommand.name ++ " : " ++ rotoCommand.message).postln;
            writeQueue.add(rotoCommand);
        } {
            ("ERROR: Serial port not open, message not added to queue: " ++ rotoCommand.name).postln;
        };
    }
}

RotoControl {
    const <supportedFirmwareVersion = '2.0.0';
    const <serialAPIVersion = '1.2';
    var <>commands;

    var <>serialHandler;

    info {
        ("Supported ROTO-CONTROL Firmware Version: " ++ supportedFirmwareVersion).postln;
        ("Serial API Version " ++ serialAPIVersion).postln;
    }

    *new { |portString|
        ^super.new.init(portString);
    }

    init { |portString|
        this.commands = Dictionary.with(*[
          'GET_FIRMWARE_VERSION' -> {RotoCommand.new(name: "GET FW VERSION", code: "2.1", message: [90, 1, 1, 0, 0], responseDecoder: GetFirmwareVersionResponseDecoder())},
          'SET_MODE' -> {RotoCommand.new(name: "SET MODE", code: "2.3", message: nil, responseDecoder: GenericResponseDecoder())},
        ]);

        this.serialHandler = SerialHandler.new(portString);
        this.serialHandler.start();

        ^this;
    }

    stop {
      this.serialHandler.stop();
    }

    //startConfigUpdate {
    //    var name = "START CONFIG UPDATE";
    //    var code = "2.4";
    //    var command;
    //    var cl = [0, 0];
    //    var message = [90, 1, 4] ++ cl;
    //
    //    command = RotoCommand.new(name, code, message, RotoControl.genericResponseDecoder);
    //    this.write(command);
    //}
    //
    //endConfigUpdate {
    //    var name = "END CONFIG UPDATE";
    //    var code = "2.5";
    //    var command;
    //    var cl = [0, 0];
    //    var message = [90, 1, 5] ++ cl;
    //
    //    command = RotoCommand.new(name, code, message, RotoControl.genericResponseDecoder);
    //    this.write(command);
    //}

    getFirmwareVersion {
        var name = "GET FW VERSION";
        var code = "2.1";
        var cl = [0, 0];
        var message = [90, 1, 1] ++ cl;
        var command = this.commands.at('GET_FIRMWARE_VERSION').value;

        command.message = message;
        this.serialHandler.write(command);
    }

    //getMode {
    //    var cl = [0, 0];
    //    var message = [90, 1, 2] ++ cl;
    //    var name = "GET MODE";
    //    var code = "2.2";
    //
    //    var responseDecoder = Routine {|byte|
    //        var state = "waiting";
    //        var firstByte = 165;
    //        var expectedLen = 4;
    //        var responseCode, mode, pageIndex;
    //        var receivedBytes = 0;
    //
    //        loop {
    //            if (receivedBytes == 0) {
    //                if (firstByte != 165) {
    //                    ("Received error: " ++ byte).postln;
    //                    state = "failed";
    //                };
    //            };
    //
    //            if (receivedBytes == 1) {
    //                responseCode = byte;
    //
    //                if (responseCode != 0) {
    //                    state = "failed";
    //                };
    //            };
    //
    //            if (state == "waiting") {
    //                if (receivedBytes == 2) {
    //                    mode = byte;
    //                };
    //
    //                if (receivedBytes == 3) {
    //                    pageIndex = byte / 8;
    //                    state = "success";
    //                    ("RotoControl Mode: [ " ++ RotoMode.getModeAsString(mode) ++ " ] - Page Index : " ++ pageIndex).postln;
    //                };
    //            };
    //
    //            receivedBytes = receivedBytes + 1;
    //
    //            byte = state.yield;
    //
    //        };
    //    };
    //
    //    var command = RotoCommand.new(name, code, message, responseDecoder);
    //    this.write(command);
    //}

    setMode { |mode, pageIndex|
        var command = this.commands.at('SET_MODE').value;
        var message;
        var cl = [0, 2];
        var pageMultiple = 8;

        if ((mode != 0) and: (mode != 1) and: (mode != 2)) {
            Error("mode must be a value of 0, 1 or 2!").throw;
        };

        message = [90, 1, 3] ++ cl ++ [mode, pageIndex * pageMultiple];

        command.message = message;
        this.serialHandler.write(command);
    }

    //setSetupName { |setupIndex, setupName|
    //    var message, command;
    //    var name = "SET SETUP NAME";
    //    var code = "3.4";
    //    var cl = [0, 14];
    //    var formattedName = setupName.toNullTerminatedASCIIArray();
    //
    //    message = [90, 2, 4] ++ cl ++ [setupIndex] ++ formattedName;
    //
    //    //command = RotoCommand.new(name, code, message, RotoControl.genericResponseDecoder);
    //    command = 'hi';
    //    this.write(command);
    //}
}

RotoKnob {
    const max14Bit = 16383;
    const max7Bit = 127;

    var <>setupIndex, <>controlIndex, <>controlMode, <>controlChannel;
    var <>controlParam, <>nrpnAddress, <>minValue, <>maxValue;
    var <>controlName, <>colorScheme, <>hapticMode;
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
        colorScheme,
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
            colorScheme: colorScheme,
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
        controlChannel   = args.at(\controlChannel)   ?? 0;
        controlParam     = args.at(\controlParam)     ?? 0;
        nrpnAddress      = args.at(\nrpnAddress)      ?? 0;
        minValue         = args.at(\minValue)         ?? 0;
        maxValue         = args.at(\maxValue)         ?? max7Bit;
        controlName      = args.at(\controlName)      ?? "";
        colorScheme      = args.at(\colorScheme)      ?? 0;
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

        if ((controlChannel) < 0 or: (controlChannel > 10)) {
            Error("RotoKnob.new: controlChannel must be between 0 and 16 (inclusive).").throw;
        };

        if ((controlMode < ControlMode.cc7Bit) or: (controlMode > ControlMode.nrpn14Bit)) {
            Error("RotoKnob.new: ControlMode must be between 0 and 4 (inclusive) - see ControlMode class").throw;
        };

        if ((ControlMode.isCC(controlMode)) and: (nrpnAddress != 0)) {
            Error("RotoKnob.new: If controlMode is cc7Bit or cc14Bit, nrpnAddress must be 0.").throw;
        };

        if ((minValue < 0) or: (minValue > max7Bit)) {
            Error("RotoKnob.new: minValue must be between 0 and 127 (inclusive).").throw;
        };

        if ((maxValue < 0) or: (maxValue > max7Bit)) {
            Error("RotoKnob.new: maxValue must be between 0 and 127 (inclusive).").throw;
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
            Error("RotoKnob.new: HapticMode must be between 0 and 3 (inclusive) - see HapticMode class").throw;
        };

        if (hapticMode == HapticMode.knobNStep) {
            if (hapticStepNames.size < 2) {
                Error("RotoKnob.new: You must provide at least 2 haptic step names for HapticMode.knobNStep").throw;
            };
            if (hapticStepNames.size > 16) {
                Error("RotoKnob.new: You must provide no more than 16 haptic step names for HapticMode.knobNStep").throw;
            };

            hapticStepNames.do { |name, i|
                if (name.isKindOf(String).not) {
                    Error("RotoKnob.new: All hapticStepNames must be strings (element at index " ++ i.asString ++ " is not a string).").throw;
                };
            };
        };

        if ((colorScheme < 0) or: (colorScheme > 82)) {
            Error("colorScheme must be between 0 and 82").throw;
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

        this.getMSBLSB(29 + (this.hapticStepNames.size * 13)).postln;
        cl = this.getMSBLSB(29 + (this.hapticStepNames.size * 13));

        si = this.setupIndex;
        ci = this.controlIndex;

        cm = this.controlMode;
        cc = this.controlChannel;
        cp = this.controlParam;

        na = if (ControlMode.isNRPN(this.controlMode)) {this.getMSBLSB(this.nrpnAddress)} {[0, 0]};
        mn = if (ControlMode.is7Bit) {[0, this.minValue]} {this.getMSBLSB(this.minValue)};
        mx = if (ControlMode.is7Bit) {[0, this.maxValue]} {this.getMSBLSB(this.maxValue)};
        cn = this.controlName.toNullTerminatedASCIIArray();

        cs = this.colorScheme;
        hm = this.hapticMode;
        ip1 = this.indentPosition1;
        ip2 = this.indentPosition2;

        hs = this.hapticStepNames.size;
        sn = if (this.hapticMode == HapticMode.knobNStep) { this.hapticStepNamesToBytes() } { [] };

        // Combine all the elements, both lists and individual values can be joined
        message = start ++ cl ++ [si, ci, cm, cc, cp] ++ na ++ mn ++ mx ++ cn ++ [cs, hm, ip1, ip2, hs] ++ sn;

        ^ Int8Array.newFrom(message);
    }
}
