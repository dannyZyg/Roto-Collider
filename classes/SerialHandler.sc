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

        if (portString.isNil or: {SerialPort.devices().includesEqual(portString.trim).not}) {
            Error("You must provide a valid port. Select from: " ++ SerialPort.devices).throw;
        };

        port = portString.trim;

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

