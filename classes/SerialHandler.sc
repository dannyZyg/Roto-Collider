SerialHandler {
  var <>writerRoutine;
  var <>readerRoutine;
  var <>serialPort;
  var <>port;
  var <>writeFile;  // Second handle on the same device, used to write each frame in a single write()
  var <>writeQueue;
  var <>activeCommand = nil;
  var <>timeoutTime = 0;
  var <>timeoutDuration = 2;
  var <>logger;
  var <>notificationDecoder;
  var <>inNotification = nil;  // nil = awaiting first byte, true = in notification frame, false = in response frame
  var <>drainUntil = 0;      // SystemClock.beats deadline: incoming bytes are discarded and writer idles until this passes
  var <>drainDuration = 0.25;   // How long to drain after a timeout/failure
  var <>openSettleTime = 0.5;  // How long to hold the queue after opening the port
  var <>nextGroupId = 0;

  *new { |port|
    ^super.new.init(port);
  }

  init { |serialPort|
    logger = RotoLogger.getInstance();

    notificationDecoder = NotificationDecoder.new({ |type, subType, payload|
      logger.logWarn(
        "Notification received but no handler registered. Type: 0x"
          ++ type.asHexString(2) ++ " SubType: 0x" ++ subType.asHexString(2)
      );
    });

    if (serialPort.isNil or: {SerialPort.devices().includesEqual(serialPort).not}) {
      logger.logError("You must provide a valid port. Select from: " ++ SerialPort.devices);
    };

    port = serialPort;
  }

  createWriterRoutine {
    ^Routine {

      loop {
        try { this.prWriterTick } { |err|
          logger.logErrorNonFatal("writer error: " ++ err.errorString);
          activeCommand = nil;  // don't get stuck on a bad command
        };

        // Yield frequently to allow the SystemClock to check timeout and process next item
        0.005.yield;
      };
    };
  }

  prWriterTick {
    var messageToSend;

    // 1. Check for Timeout
    if (
      activeCommand.notNil
        and: { timeoutTime > 0 }
        and: { SystemClock.beats > timeoutTime }
    ) {
      if (activeCommand.responseDecoder.timedOut == \success) {
        this.handleResponseState(\success, nil);
      } {
        this.abortActiveCommand("TIMED OUT");
      };
    };

    // 2. Process the Write Queue
    //
    // drainUntil holds the queue while stray bytes from an aborted command are discarded.
    if (
      activeCommand.isNil
        and: { writeQueue.notEmpty }
        and: { SystemClock.beats >= drainUntil }
    ) {

      // Get the message from the front of the queue
      activeCommand = writeQueue.removeAt(0);

      // Convert message List to Int8Array for SerialPort
      messageToSend = Int8Array.newFrom(activeCommand.message);

      logger.logDebug(
        "Sending command: " ++ "<" ++ activeCommand.name ++ " : " ++ activeCommand.code ++ ">"
      );

      // Send the message
      if (serialPort.notNil and: { serialPort.isOpen } and: { writeFile.notNil }) {
        logger.logDebug(
          "Sending (hex): " ++ messageToSend.collect ({|i| i.asHexString(2); }).join(" ")
        );

        // IMPORTANT
        // Don't use SerialPort.put/putAll: they issue one write() per byte, so the frame
        // reaches ROTO split across many tiny USB packets and its parser misreads it
        // (wrong fields, wrong mode, 0xFB errors, input lockups; ~90% of frames corrupted
        // in testing). Writing the whole frame through the File handle sends it in one write().
        writeFile.write(messageToSend);
        writeFile.flush;

        // Set the timeout for the expected response
        timeoutTime = SystemClock.beats + timeoutDuration;
      } {
        logger.logError("Port not open, skipping command: " ++ activeCommand.name);
        activeCommand = nil; // Clear command to process the next one
      };
    };
  }

  createReaderRoutine {
    ^Routine {
      loop {

        try { this.prReaderTick } { |err|
          logger.logErrorNonFatal("reader error: " ++ err.errorString);
          inNotification = nil;
        };

        0.005.yield;
      };
    };
  }

  prReaderTick {
    if (serialPort.notNil and: { serialPort.isOpen }) {
      var byte = serialPort.next; // non-blocking; nil when buffer is empty
      while { byte.notNil } {
        logger.logDebug("Received byte: 0x" ++ byte.asHexString(2));
        this.handleIncomingByte(byte);
        byte = serialPort.next;
      };
    };
  }

  startReadAndWriteRoutines {
    writerRoutine !? { _.stop };
    readerRoutine !? { _.stop };

    writeQueue = List.new;
    activeCommand = nil;
    timeoutTime = 0;
    inNotification = nil;

    // Hold the queue briefly after opening: commands sent straight away have locked up ROTO's input
    drainUntil = SystemClock.beats + openSettleTime;

    writerRoutine = this.createWriterRoutine.play(SystemClock);
    readerRoutine = this.createReaderRoutine.play(SystemClock);
  }

  cmdPeriod {
    if (serialPort.notNil) {
      logger.logDebug("CmdPeriod: restarting serial routines");
      this.startReadAndWriteRoutines;
    };
  }

  handleIncomingByte { |byte|
    var responseState;

    // --- Drain ---
    // After a timeout/failure, discard everything for drainDuration so a late response
    // can't be attributed to the next command, or misread as a notification.
    if (SystemClock.beats < drainUntil) {
      logger.logDebug("Draining stray byte: 0x" ++ byte.asHexString(2));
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
      logger.logDebug(
        "WARNING: Received unsolicited response byte (0x" ++ byte.asHexString(2) ++ ") with no active command"
      );
      inNotification = nil; // reset frame state so next frame can be routed correctly
      ^this;
    };

    // Pass the byte to the active command's response decoder
    responseState = activeCommand.responseDecoder.next(byte);

    this.handleResponseState(responseState, byte);
  }

  // byte is the last byte received, or nil when the state came from a timeout
  handleResponseState { |responseState, byte|
    var command = activeCommand;

    // State machine logic for the response
    if (responseState == \success) {
      if (command.message.notNil) {
        logger.logInfo("SUCCESS: Command <" ++ command.name ++ "> completed.");
      };

      activeCommand = nil;
      inNotification = nil;

      // Runs inside the reader/writer routines: an error in the callback must not stop them
      if (command.onSuccess.notNil) {
        try {
          command.onSuccess.value(command);
        } { |error|
          logger.logErrorNonFatal("onSuccess callback failed: " ++ error.errorString);
        };
      };
    };

    if (responseState == \failed) {
      this.abortActiveCommand(
        if (byte.notNil) { "FAILED (Code: " ++ byte ++ ")" } { "FAILED" }
      );
    };
  }

  // Gives up on the active command, drops the rest of its group (except alwaysRun commands)
  // and starts draining so any late/stray response bytes are discarded.
  abortActiveCommand { |reason|
    var group = activeCommand.group;
    var dropped;

    logger.logErrorNonFatal(
      "Command <" ++ activeCommand.name ++ "> " ++ reason ++ " — giving up"
    );

    if (group.notNil) {
      dropped = writeQueue.select { |cmd| (cmd.group == group) and: { cmd.alwaysRun.not } };
      writeQueue = writeQueue.reject { |cmd| dropped.includes(cmd) };

      if (dropped.notEmpty) {
        logger.logErrorNonFatal(
          "Aborted rest of group, dropped: " ++ dropped.collect { |cmd| "<" ++ cmd.name ++ ">" }.join(
            " "
          )
        );
      };
    };

    activeCommand = nil;
    timeoutTime = 0;
    inNotification = nil; // Reset frame state so next frame is routed correctly
    drainUntil = SystemClock.beats + drainDuration;
  }

  setNotificationAction { |action|
    notificationDecoder = NotificationDecoder.new(action);
  }

  start {
    if (serialPort.notNil and: {serialPort.isOpen}) {
      logger.logInfo("SerialPort is already open - not starting SerialHandler")
      ^this;
    };

    serialPort = SerialPort.new(
      port: port,
      baudrate: 115200,
      databits: 8,
      stopbit: false, // false for 1 bit stop
      parity: nil,
      // Not exclusive: writeFile needs to open the same device. SerialPort configures
      // the line settings first, so the File handle inherits them.
      exclusive: false
    );

    // Verify if the port opened successfully
    if (serialPort.isOpen) {
      logger.logInfo("Serial port opened successfully: " ++ port);

      // All frames are written through this handle (see the writer routine for why).
      // "ab" rather than "wb" to avoid O_TRUNC on the device
      writeFile = File(port, "ab");
      if (writeFile.isOpen.not) {
        writeFile = nil;
        serialPort.close;
        serialPort = nil;
        logger.logError("Failed to open write handle for serial port: " ++ port);
      };

      serialPort.doneAction = { logger.logInfo("RotoControl serial port got closed.") };

      this.startReadAndWriteRoutines();
      CmdPeriod.add(this);
    } {
      logger.logError(
        "Failed to open serial port! Check name, permissions, or if it's in use."
      );
      serialPort = nil;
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
    if (writerRoutine.notNil) {
      writerRoutine.stop;
    };
    if (readerRoutine.notNil) {
      readerRoutine.stop;
    };

    writeQueue = List.new;

    CmdPeriod.remove(this);
  }

  write { |rotoCommand|
    if (rotoCommand.message.isNil) {
      logger.logError("Command message is not set");
    };

    if (serialPort.notNil and: { serialPort.isOpen }) {
      logger.logDebug(
        "Adding command to write queue: " ++ rotoCommand.name ++ " : " ++ rotoCommand.message
      );
      writeQueue.add(rotoCommand);
    } {
      logger.logErrorNonFatal(
        "Serial port not open, message not added to queue: " ++ rotoCommand.name
      );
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

