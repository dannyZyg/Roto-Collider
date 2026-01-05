SerialHandler {

    var <>writerRoutine;
    var <>readerRoutine;
    var <>serialPort;
    var <>port;
    var <>writeQueue;
    var <>activeCommand;
    var <>timeoutTime;
    var <>logger;

    *new { |portString, rotoLogger|
        ^super.new.init(portString, rotoLogger);
    }

    init { |portString, rotoLogger|
        logger = rotoLogger;
        activeCommand = nil;
        timeoutTime = 0;

        writeQueue = List.new;

        if (portString.isNil or: {SerialPort.devices().includesEqual(portString.trim).not}) {
            this.logger.logError("You must provide a valid port. Select from: " ++ SerialPort.devices);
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
                        this.logger.logDebug("TIMEOUT: No response received for command <" ++ activeCommand.name ++ ">.");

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

                    this.logger.logDebug("Sending command: " ++ "<" ++ activeCommand.name ++ " : " ++ activeCommand.code ++ ">");

                    // Send the message
                    if (serialPort.notNil and: {serialPort.isOpen}) {
                        this.logger.logDebug("Sending (hex): " ++ messageToSend.collect ({|i| i.asHexString(2); }).join(" "));
                        serialPort.putAll(messageToSend);

                        // Set the timeout for the expected response
                        timeoutTime = SystemClock.beats + timeoutDuration;
                    } {
                        this.logger.logError("Port not open, skipping command: " ++ activeCommand.name);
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
                    this.logger.logDebug("Received byte: " ++ byte);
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
            this.logger.logDebug("WARNING: Received unsolicited byte (0x" ++ byte.asHexString ++ ")");
            ^this;
        };

        // Pass the byte to the active command's response decoder
        responseState = activeCommand.responseDecoder.next(byte);

        // State machine logic for the response
        if (responseState == \success) {
            this.logger.logInfo("SUCCESS: Command <" ++ activeCommand.name ++ "> completed.");
            activeCommand = nil; // Clear the active command
        };

        if (responseState == \failed) {
            this.logger.logError("Command <" ++ activeCommand.name ++ "> FAILED (Code: " ++ byte ++ ")");
            activeCommand = nil; // Clear the active command
        };

        // The 'waiting' state does nothing; it just means the decoder needs more bytes.
        // It's up to the writerRoutine's timeout to stop it if it waits too long.
    }

    flush {
        this.logger.logDebug("Flush serial buffer");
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
            this.logger.logInfo("Serial port opened successfully: " ++ this.port);
            this.writerRoutine.play(SystemClock);
            this.readerRoutine.play(SystemClock);
        } {
            this.logger.logError("Failed to open serial port! Check name, permissions, or if it's in use.");
            this.serialPort = nil;
        };

        // Set a doneAction for when the port closes
        this.serialPort.doneAction = { this.logger.logInfo("RotoControl serial port got closed.")};
    }

    stop {
        if (serialPort.notNil) {
            serialPort.close;
            serialPort = nil;
        };
        if (writerRoutine.notNil && writerRoutine.isPlaying) {
            writerRoutine.stop;
            this.logger.logDebug("RotoControl Writer Routine stopped.");
        };
        if (readerRoutine.notNil && readerRoutine.isPlaying) {
            readerRoutine.stop;
            this.logger.logDebug("RotoControl Reader Routine stopped.");
        };
    }

    write { |rotoCommand|
        if (rotoCommand.class != RotoCommand) {
            this.logger.logError("Argument is not an instance of RotoCommand");
        };

        if (rotoCommand.message.isNil) {
            this.logger.logError("Command message is not set");
        };

        if (serialPort.notNil && serialPort.isOpen) {
            this.logger.logDebug("Adding command to write queue: " ++ rotoCommand.name ++ " : " ++ rotoCommand.message);
            writeQueue.add(rotoCommand);
        } {
            this.logger.logError("Serial port not open, message not added to queue: " ++ rotoCommand.name);
        };
    }
}

