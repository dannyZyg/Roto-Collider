SerialHandler {

  var <>writerRoutine;
  var <>readerRoutine;
  var <>serialPort;
  var <>port;
  var <>writeFile;  // Second handle on the same device, used to write each frame in a single write()
  var <>writeQueue;
  var <>activeCommand;
  var <>timeoutTime;
  var <>logger;
  var <>configUpdateDelay;
  var <>postCommandDelayUntil;  // SystemClock.beats deadline: writer idles until this passes
  var <>notificationDecoder;
  var <>inNotification;  // nil = awaiting first byte, true = in notification frame, false = in response frame
  var <>drainUntil;      // SystemClock.beats deadline: incoming bytes are discarded and writer idles until this passes
  var <>drainDuration;   // Minimum drain time after a timeout/failure
  var <>drainQuietTime;  // Each byte received while draining extends the drain by this much
  var <>nextGroupId;
  var <>lastResponseByteTime;  // SystemClock.beats of the last byte routed to the active command; nil until one arrives
  var <>responseIdleTime;      // Quiet time after which the active decoder's lineIdle is called

  *new { |port, configUpdateDelay = 0|
    ^super.new.init(port, configUpdateDelay);
  }

  init { |port, aConfigUpdateDelay|
    logger = RotoLogger.getInstance();
    activeCommand = nil;
    timeoutTime = 0;
    postCommandDelayUntil = 0;
    configUpdateDelay = aConfigUpdateDelay;
    drainUntil = 0;
    responseIdleTime = 0.1;
    drainDuration = 0.25;
    drainQuietTime = 0.1;
    nextGroupId = 0;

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
        // a response (i.e. after the write and before ACK/timeout).  It is 0 during
        // the post-command idle window (postCommandDelayUntil) so the timeout
        // branch below correctly does not fire during that period.
        if (activeCommand.notNil and: { timeoutTime > 0 }) {
          // Bytes have arrived but the line has gone quiet: let decoders without a fixed
          // response length (e.g. DebugResponseDecoder) decide whether the frame is complete
          if (
            lastResponseByteTime.notNil
              and: { (SystemClock.beats - lastResponseByteTime) > responseIdleTime }
          ) {
            this.handleResponseState(activeCommand.responseDecoder.lineIdle, nil);
          };
        };

        if (activeCommand.notNil and: { timeoutTime > 0 }) {
          // We are waiting for a response; check if we've timed out
          if (SystemClock.beats > timeoutTime) {
            this.abortActiveCommand("TIMED OUT");
          };
        };

        // 2. Process the Write Queue
        //
        // postCommandDelayUntil > 0 means we finished a START_CONFIG_UPDATE ACK
        // and are giving the device time to prepare its session before we send the
        // payload command.  activeCommand is nil during this window (clean state).
        // drainUntil holds the queue while stray bytes from an aborted command are discarded.
        if (
          activeCommand.isNil
            and: { writeQueue.notEmpty }
            and: { SystemClock.beats >= postCommandDelayUntil }
            and: { SystemClock.beats >= drainUntil }
        ) {

          // Get the message from the front of the queue
          activeCommand = writeQueue.removeAt(0);

          // Convert message List to Int8Array for SerialPort
          messageToSend = Int8Array.newFrom(activeCommand.message);

          this.logger.logDebug(
            "Sending command: " ++ "<" ++ activeCommand.name ++ " : " ++ activeCommand.code ++ ">"
          );

          // Send the message
          if (serialPort.notNil and: { serialPort.isOpen } and: { writeFile.notNil }) {
            this.logger.logDebug(
              "Sending (hex): " ++ messageToSend.collect ({|i| i.asHexString(2); }).join(" ")
            );
            // Don't use SerialPort.put/putAll: they issue one write() per byte, so the frame
            // reaches ROTO split across many tiny USB packets and its parser misreads it
            // (wrong fields, wrong mode, 0xFB errors, input lockups; ~90% of frames corrupted
            // in testing). Writing the whole frame through the File handle sends it in one write().
            writeFile.write(messageToSend);
            writeFile.flush;

            // Set the timeout for the expected response
            timeoutTime = SystemClock.beats + timeoutDuration;
            lastResponseByteTime = nil;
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

    // --- Drain ---
    // After a timeout/failure, discard everything until the line has been quiet for
    // drainQuietTime, so a late response can't be attributed to the next command.
    if (SystemClock.beats < drainUntil) {
      this.logger.logDebug("Draining stray byte: 0x" ++ byte.asHexString(2));
      drainUntil = drainUntil.max(SystemClock.beats + drainQuietTime);
      ^this;
    };

    // --- Frame routing ---
    // On the first byte of a new frame, decide which path to take:
    //   0x5A (90)  → notification FROM ROTO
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
      this.logger.logDebug(
        "WARNING: Received unsolicited response byte (0x" ++ byte.asHexString(2) ++ ") with no active command"
      );
      inNotification = nil; // reset frame state so next frame can be routed correctly
      ^this;
    };

    // Pass the byte to the active command's response decoder
    lastResponseByteTime = SystemClock.beats;
    responseState = activeCommand.responseDecoder.next(byte);

    this.handleResponseState(responseState, byte);
  }

  // byte is the last byte received, or nil when the state came from lineIdle
  handleResponseState { |responseState, byte|
    // State machine logic for the response
    if (responseState == \success) {
      this.logger.logInfo("SUCCESS: Command <" ++ activeCommand.name ++ "> completed.");

      // If this was START CONFIG UPDATE or END CONFIG UPDATE, enforce post-ACK delay.
      // - After START: hardware needs time to initialize its config update session
      // - After END: hardware needs time to commit/save changes before a new session
      if ((activeCommand.name == "START CONFIG UPDATE") or:
        (activeCommand.name == "END CONFIG UPDATE")) {
        postCommandDelayUntil = SystemClock.beats + configUpdateDelay;
        this.logger.logDebug("Config update delay active for " ++ configUpdateDelay ++ "s");
      };

      activeCommand = nil;
      inNotification = nil;
    };

    if (responseState == \failed) {
      this.abortActiveCommand(
        if (byte.notNil) { "FAILED (Code: " ++ byte ++ ")" } { "FAILED (on idle)" }
      );
    };
  }

  // Gives up on the active command, drops the rest of its group (except alwaysRun commands)
  // and starts draining so any late/stray response bytes are discarded.
  abortActiveCommand { |reason|
    var group = activeCommand.group;
    var dropped;

    this.logger.logErrorNonFatal(
      "Command <" ++ activeCommand.name ++ "> " ++ reason ++ " — giving up"
    );

    if (group.notNil) {
      dropped = writeQueue.select { |cmd| (cmd.group == group) and: { cmd.alwaysRun.not } };
      writeQueue = writeQueue.reject { |cmd| dropped.includes(cmd) };

      if (dropped.notEmpty) {
        this.logger.logErrorNonFatal(
          "Aborted rest of group, dropped: " ++ dropped.collect { |cmd| "<" ++ cmd.name ++ ">" }.join(
            " "
          )
        );
      };
    };

    activeCommand = nil;
    timeoutTime = 0;
    postCommandDelayUntil = 0; // Cancel any pending post-command idle
    inNotification = nil; // Reset frame state so next frame is routed correctly
    drainUntil = SystemClock.beats + drainDuration;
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
      // Not exclusive: writeFile needs to open the same device. SerialPort configures
      // the line settings first, so the File handle inherits them.
      exclusive: false
    );

    // Verify if the port opened successfully
    if (this.serialPort.isOpen) {
      this.logger.logInfo("Serial port opened successfully: " ++ this.port);

      // All frames are written through this handle (see the writer routine for why).
      // "ab" rather than "wb" to avoid O_TRUNC on the device
      writeFile = File(this.port, "ab");
      if (writeFile.isOpen.not) {
        writeFile = nil;
        this.serialPort.close;
        this.serialPort = nil;
        this.logger.logError("Failed to open write handle for serial port: " ++ this.port);
      };

      this.serialPort.doneAction = { this.logger.logInfo("RotoControl serial port got closed.") };
      this.writerRoutine.play(SystemClock);
      this.readerRoutine.play(SystemClock);
    } {
      this.logger.logError(
        "Failed to open serial port! Check name, permissions, or if it's in use."
      );
      this.serialPort = nil;
    };
  }

  stop {
    if (writeFile.notNil) {
      writeFile.close;
      writeFile = nil;
    };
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
      this.logger.logDebug(
        "Adding command to write queue: " ++ rotoCommand.name ++ " : " ++ rotoCommand.message
      );
      writeQueue.add(rotoCommand);
    } {
      this.logger.logError("Serial port not open, message not added to queue: " ++ rotoCommand.name);
    };
  }

  // Queues commands as a unit: if one fails or times out, the remaining ones are dropped
  // (except those marked alwaysRun).
  writeGroup { |rotoCommands|
    nextGroupId = nextGroupId + 1;

    rotoCommands.do { |rotoCommand|
      rotoCommand.group = nextGroupId;
      this.write(rotoCommand);
    };
  }
}

