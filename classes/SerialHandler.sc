SerialHandler {

    var <>writerRoutine;
    var <>readerRoutine;
    var <>serialPort;
    var <>port;
    var <>writeQueue;
    var <>activeCommand;
    var <>timeoutTime;
    var <>logger;
    var <>configUpdateDelay;
    var <>postCommandDelayUntil;  // SystemClock.beats deadline: writer idles until this passes
    var <>notificationDecoder;
    var <>inNotification;  // nil = awaiting first byte, true = in notification frame, false = in response frame

    *new { |port, configUpdateDelay = 0|
        ^super.new.init(port, configUpdateDelay);
    }

    init { |port, aConfigUpdateDelay|
        logger = RotoLogger.getInstance();
        activeCommand = nil;
        timeoutTime = 0;
        postCommandDelayUntil = 0;
        configUpdateDelay = aConfigUpdateDelay;

        writeQueue = List.new;
        inNotification = nil;
        notificationDecoder = NotificationDecoder.new({ |type, subType, payload|
            this.logger.logWarn(
                "Notification received but no handler registered. Type: 0x"
                ++ type.asHexString(2) ++ " SubType: 0x" ++ subType.asHexString(2)
            );
        });

        if (port.isNil or: {SerialPort.devices().includesEqual(port).not}) {
            this.logger.logError("You must provide a valid port. Select from: " ++ SerialPort.devices);
        };

        this.port = port;

        writerRoutine = Routine {
            var timeoutDuration = 0.5; // Response timeout: 500ms
            var messageToSend;

            loop {
                // 1. Check for Command Completion/Timeout
                //
                // Invariant: timeoutTime is only non-zero while we are actively awaiting
                // a response (i.e. after putAll and before ACK/timeout).  It is 0 during
                // the post-command idle window (postCommandDelayUntil) so the timeout
                // branch below correctly does not fire during that period.
                if (activeCommand.notNil and: { timeoutTime > 0 }) {
                    // We are waiting for a response; check if we've timed out
                    if (SystemClock.beats > timeoutTime) {
                        this.logger.logErrorNonFatal("Command <" ++ activeCommand.name ++ "> TIMED OUT — giving up");

                        activeCommand = nil;
                        timeoutTime = 0;
                        postCommandDelayUntil = 0; // Cancel any pending post-command idle
                        inNotification = nil; // Reset frame state so next frame is routed correctly
                    };
                };

                // 2. Process the Write Queue
                //
                // postCommandDelayUntil > 0 means we finished a START_CONFIG_UPDATE ACK
                // and are giving the device time to prepare its session before we send the
                // payload command.  activeCommand is nil during this window (clean state).
                if (activeCommand.isNil and: {writeQueue.notEmpty} and: { SystemClock.beats >= postCommandDelayUntil }) {

                    // Get the message from the front of the queue
                    activeCommand = writeQueue.removeAt(0);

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
                // Guard against serialPort being nil (before start or after stop)
                if (serialPort.notNil and: { serialPort.isOpen }) {
                    // Drain all bytes available this cycle rather than one per poll.
                    // At 115200 baud a byte arrives every ~87 µs; a single 5 ms poll
                    // window can accumulate ~57 bytes (e.g. a 12-byte firmware-version
                    // response takes 12 cycles = 60 ms if we only read one per tick).
                    var byte = serialPort.next; // non-blocking; nil when buffer is empty
                    while { byte.notNil } {
                        this.logger.logDebug("Received byte: 0x" ++ byte.asHexString(2));
                        this.handleIncomingByte(byte);
                        byte = serialPort.next;
                    };
                };
                0.005.yield; // Yield to keep the clock cooperative
            };
        };

        ^this;
    }

    handleIncomingByte { |byte|
        var responseState;

        // --- Frame routing ---
        // On the first byte of a new frame, decide which path to take:
        //   0x5A (90)  → unsolicited notification FROM ROTO
        //   0xA5 (165) → response to an outgoing command
        if (inNotification.isNil) {
            if (byte == 90) {
                inNotification = true;
                notificationDecoder.reset;
            } {
                inNotification = false;
            };
        };

        // --- Notification path ---
        if (inNotification == true) {
            var result = notificationDecoder.next(byte);
            if (result == \success or: { result == \failed }) {
                inNotification = nil;
            };
            ^this;
        };

        // --- Response path ---
        if (activeCommand.isNil) {
            this.logger.logDebug("WARNING: Received unsolicited response byte (0x" ++ byte.asHexString(2) ++ ") with no active command");
            inNotification = nil; // reset frame state so next frame can be routed correctly
            ^this;
        };

        // Pass the byte to the active command's response decoder
        responseState = activeCommand.responseDecoder.next(byte);

        // State machine logic for the response
        if (responseState == \success) {
            this.logger.logInfo("SUCCESS: Command <" ++ activeCommand.name ++ "> completed.");
            activeCommand = nil;
            inNotification = nil;
        };

        if (responseState == \failed) {
            this.logger.logErrorNonFatal("Command <" ++ activeCommand.name ++ "> FAILED (Code: " ++ byte ++ ") — giving up");
            inNotification = nil;
            activeCommand = nil;
        };
    }

    setNotificationAction { |action|
        notificationDecoder = NotificationDecoder.new(action);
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
            this.serialPort.doneAction = { this.logger.logInfo("RotoControl serial port got closed.") };
            this.writerRoutine.play(SystemClock);
            this.readerRoutine.play(SystemClock);
        } {
            this.logger.logError("Failed to open serial port! Check name, permissions, or if it's in use.");
            this.serialPort = nil;
        };
    }

    stop {
        if (serialPort.notNil) {
            serialPort.close;
            serialPort = nil;
        };
        if (writerRoutine.notNil and: { writerRoutine.isPlaying }) {
            writerRoutine.stop;
            this.logger.logDebug("RotoControl Writer Routine stopped.");
        };
        if (readerRoutine.notNil and: { readerRoutine.isPlaying }) {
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

        if (serialPort.notNil and: { serialPort.isOpen }) {
            this.logger.logDebug("Adding command to write queue: " ++ rotoCommand.name ++ " : " ++ rotoCommand.message);
            writeQueue.add(rotoCommand);
        } {
            this.logger.logError("Serial port not open, message not added to queue: " ++ rotoCommand.name);
        };
    }
}

