RotoControl {
  const <supportedFirmwareVersion = '3.2.1';
  const <serialAPIVersion = '1.3';
  var <>logger;
  var <>commands;
  var <>serialHandler;
  var >midiHandler; // created on first use, see midiHandler
  var <setups; // setup index -> RotoSetup, the last one sent to each setup
  var <currentMode, <currentSetupIndex; // as last reported by the device, nil until known
  var pendingDefaults; // setup indices sent by sendSetup whose controls haven't been moved to the defaults yet
  // Seconds to wait before moving the controls. ROTO resets its knob positions shortly after acknowledging
  // a config update, and gives no signal when it's done (a GET MODE round trip comes back before the reset),
  // so CCs sent any sooner are lost. 0.2 worked in testing; 0.5 leaves a margin.
  var <>defaultsDelay = 0.5;

  // Notification callbacks, called when ROTO reports a change made on the device.
  // They run on SystemClock: wrap GUI code in { }.defer
  var <>onSetMode;               // { |mode, pageIndex| }
  var <>onSetSetup;              // { |setupIndex| }
  var <>onMidiControlLearned;    // { |setupIndex, controlType, controlIndex| }
  var <>onSetPlugin;             // { |pluginHash| }
  var <>onPluginControlLearned;  // { |pluginHash, controlType, controlIndex| }

  info {
    ("Supported ROTO-CONTROL Firmware Version: " ++ supportedFirmwareVersion).postln;
    ("Serial API Version " ++ serialAPIVersion).postln;
  }

  *new { |port|
    port = port ?? { this.findRotoControlPort };
    ^super.new.init(port);
  }

  *findRotoControlPort {
    var iface, discoveredPort;
    var lines = "ioreg -r -n Roto-Control -l -w0 | grep -E 'kUSBString|IOCalloutDevice'"
      .unixCmdGetStdOut.split($\n);
    lines.do { |l|
      if(l.contains("kUSBString")) { iface = l.split($").at(3) };
      if(l.contains("IOCalloutDevice") and: { iface == "Serial Config" }) {
        discoveredPort = l.split($").at(3)
      };
    };
    ^discoveredPort;
  }

  init { |port|
    this.commands = Dictionary.with(*[
      'GET_FIRMWARE_VERSION' -> {
        RotoCommand.new(
          name: "GET FW VERSION",
          code: "2.1",
          message: [90, 1, 1, 0, 0],
          responseDecoder: GetFirmwareVersionResponseDecoder()
        )
      },
      'GET_MODE' -> {
        RotoCommand.new(
          name: "GET MODE",
          code: "2.2",
          message: [90, 1, 2, 0, 0],
          responseDecoder: GetModeResponseDecoder()
        )
      },
      'SET_MODE' -> {
        RotoCommand.new(
          name: "SET MODE",
          code: "2.3",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'START_CONFIG_UPDATE' -> {
        RotoCommand.new(
          name: "START CONFIG UPDATE",
          code: "2.4",
          message: [90, 1, 4, 0, 0],
          responseDecoder: GenericResponseDecoder()
        )
      },
      'END_CONFIG_UPDATE' -> {
        RotoCommand.new(
          name: "END CONFIG UPDATE",
          code: "2.5",
          message: [90, 1, 5, 0, 0],
          responseDecoder: GenericResponseDecoder()
        )
      },
      'GET_CURRENT_SETUP' -> {
        RotoCommand.new(
          name: "GET CURRENT SETUP",
          code: "3.1",
          message: [90, 2, 1, 0, 0],
          responseDecoder: GetSetupResponseDecoder()
        )
      },
      'GET_SETUP' -> {
        RotoCommand.new(
          name: "GET SETUP",
          code: "3.2",
          message: nil,
          responseDecoder: GetSetupResponseDecoder()
        )
      },
      'SET_SETUP' -> {
        RotoCommand.new(
          name: "SET SETUP",
          code: "3.3",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'SET_SETUP_NAME' -> {
        RotoCommand.new(
          name: "SET SETUP NAME",
          code: "3.4",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'GET_KNOB_CONTROL_CONFIG' -> {
        RotoCommand.new(
          name: "GET KNOB CONTROL CONFIG",
          code: "3.5",
          message: nil,
          responseDecoder: GetKnobControlConfigResponseDecoder(multiLine: true)
        )
      },
      'GET_SWITCH_CONTROL_CONFIG' -> {
        RotoCommand.new(
          name: "GET SWITCH CONTROL CONFIG",
          code: "3.6",
          message: nil,
          responseDecoder: GetSwitchControlConfigResponseDecoder(multiLine: true)
        )
      },
      'SET_KNOB_CONTROL_CONFIG' -> {
        RotoCommand.new(
          name: "SET KNOB CONTROL CONFIG",
          code: "3.7",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'SET_SWITCH_CONTROL_CONFIG' -> {
        RotoCommand.new(
          name: "SET SWITCH CONTROL CONFIG",
          code: "3.8",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'CLEAR_CONTROL_CONFIG' -> {
        RotoCommand.new(
          name: "CLEAR CONTROL CONFIG",
          code: "3.9",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
      'CLEAR_MIDI_SETUP' -> {
        RotoCommand.new(
          name: "CLEAR MIDI SETUP",
          code: "3.10",
          message: nil,
          responseDecoder: GenericResponseDecoder()
        )
      },
    ]);

    this.logger = RotoLogger.getInstance();
    try {
      this.serialHandler = SerialHandler.new(port);
      this.serialHandler.setNotificationAction({ |type, subType, payload|
        this.handleNotification(type, subType, payload);
      });
      this.serialHandler.start();
    } {|error|
      switch(error.species.name)
        { 'PrimitiveFailedError' } {
          if (error.errorString.containsi("'_SerialPort_Open' failed")) {
            Error("Unable to open serial port - ensure ROTO-SETUP is not open!").throw;
          }
        }
    };

    setups = IdentityDictionary.new;
    pendingDefaults = Set.new;

    ^this;
  }

  // \debug also dumps every response raw via DebugResponseDecoder instead of its usual decoder
  // (except commands with an onSuccess, which need the decoded response).
  // Useful when adding a new command; note each command then waits for the full response timeout.
  setLogLevel { |level|
    this.logger.setLevel(level);
    this.serialHandler.debugResponses = (level == \debug);
  }

  stop {
    this.serialHandler.stop();
    midiHandler !? { midiHandler.stop };
  }

  // Created on first use, so configuring controls doesn't require MIDI
  midiHandler {
    if (midiHandler.isNil) {
      midiHandler = RotoMIDIHandler.new;
      midiHandler.listen;
    };
    ^midiHandler;
  }

  handleNotification { |type, subType, payload|
    // Type 01: GENERAL
    if (type == 1) {
      // 03: SET MODE — payload: [AM, PI]
      if (subType == 3) {
        var mode = RotoMode.fromCode(payload[0]) ?? { payload[0] };
        var pageIndex = payload[1] div: 8;
        this.logger.logInfo(
          "NOTIFICATION — SET MODE: mode=" ++ mode
            ++ " page=" ++ pageIndex
        );
        currentMode = mode;
        this.runCallback({ this.sendPendingDefaults });
        this.runCallback(onSetMode, mode, pageIndex);
        ^this;
      };
    };

    // Type 02: MIDI
    if (type == 2) {
      // 03: SET SETUP — payload: [SI]
      if (subType == 3) {
        var setupIndex = payload[0];
        this.logger.logInfo(
          "NOTIFICATION — SET SETUP: setupIndex=" ++ setupIndex
        );
        currentSetupIndex = setupIndex;
        this.runCallback({ this.sendPendingDefaults });
        this.runCallback(onSetSetup, setupIndex);
        ^this;
      };
      // 0B: MIDI CONTROL LEARNED — payload: [SI, CT, CI]
      if (subType == 11) {
        var setupIndex = payload[0];
        var controlType = RotoControlType.fromCode(payload[1]) ?? { payload[1] };
        var controlIndex = payload[2];
        this.logger.logInfo(
          "NOTIFICATION — MIDI CONTROL LEARNED: setupIndex=" ++ setupIndex
            ++ " controlType=" ++ controlType
            ++ " controlIndex=" ++ controlIndex
        );
        this.runCallback(onMidiControlLearned, setupIndex, controlType, controlIndex);
        ^this;
      };
    };

    // Type 03: PLUGIN
    if (type == 3) {
      // 05: SET PLUGIN — payload: PH:8
      if (subType == 5) {
        var hash = this.pluginHashToString(payload);
        this.logger.logInfo(
          "NOTIFICATION — SET PLUGIN: hash=" ++ hash
        );
        this.runCallback(onSetPlugin, hash);
        ^this;
      };
      // 0E: PLUGIN CONTROL LEARNED — payload: [PH:8, CT, CI]
      if (subType == 14) {
        var hash = this.pluginHashToString(payload[0..7]);
        var controlType = RotoControlType.fromCode(payload[8]) ?? { payload[8] };
        var controlIndex = payload[9];
        this.logger.logInfo(
          "NOTIFICATION — PLUGIN CONTROL LEARNED: hash=" ++ hash
            ++ " controlType=" ++ controlType
            ++ " controlIndex=" ++ controlIndex
        );
        this.runCallback(onPluginControlLearned, hash, controlType, controlIndex);
        ^this;
      };
    };

    this.logger.logWarn(
      "NOTIFICATION — Unknown: type=0x" ++ type.asHexString(2)
        ++ " subType=0x" ++ subType.asHexString(2)
    );
  }

  // Callbacks run inside the serial reader routine: an error in one must not stop it reading
  runCallback { |callback ... args|
    try {
      callback.value(*args);
    } { |error|
      this.logger.logErrorNonFatal("Notification callback failed: " ++ error.errorString);
    };
  }

  // Moves the device's controls to the current values of the RotoSetup on the current setup,
  // so they come back where they were left after a setup or page change.
  // Sends every control, not just the current page's.
  // Moves the current setup's controls to the spec defaults if sendSetup hasn't done so yet.
  // Only needed once per sendSetup: ROTO remembers control positions across setup and page changes.
  sendPendingDefaults {
    var index = currentSetupIndex;

    if (currentMode.notNil and: { currentMode != \midi }) { ^this };
    if (pendingDefaults.includes(index).not) { ^this };

    pendingDefaults.remove(index);
    SystemClock.sched(defaultsDelay, {
      setups[index] !? { |rotoSetup| rotoSetup.sendToDevice };
      nil
    });
  }

  // PH: 8-byte plugin hash, as a hex string e.g. "0123456789ABCDEF"
  pluginHashToString { |bytes|
    ^bytes.collect({ |b| b.asHexString(2) }).join;
  }

  *showColours {
    RotoColours.drawColourPalette();
  }

  showColours {
    RotoColours.drawColourPalette();
  }

  getFirmwareVersion {
    var command = this.commands.at('GET_FIRMWARE_VERSION').value;
    this.serialHandler.write(command);
  }

  getMode {
    var command = this.commands.at('GET_MODE').value;
    command.onSuccess = { |cmd| currentMode = cmd.responseDecoder.mode };
    this.serialHandler.write(command);
  }

  setMode { |mode, pageIndex = 0|
    var command = this.commands.at('SET_MODE').value;
    var message;
    var cl = [0, 2];
    var pageMultiple = 8;
    var maxPageIndex;

    RotoMode.validate(mode, "setMode: mode");

    // 8 controls per page: MIDI setups have 32 controls (CI 00-1F) = 4 pages,
    // PLUGINs have 64 (CI 00-3F) = 8 pages. MIX pages depend on the DAW's track
    // count, so only bound it so that PI (pageIndex * 8) fits in a byte.
    maxPageIndex = case
      { mode == \midi } { 3 }
      { mode == \plugin } { 7 }
      { (255 / pageMultiple).floor.asInteger };

    if (pageIndex.isInteger.not or: { pageIndex < 0 } or: { pageIndex > maxPageIndex }) {
      Error(
        "pageIndex must be an integer between 0 and " ++ maxPageIndex
          ++ " for \\" ++ mode ++ " mode"
      ).throw;
    };

    message = [90, 1, 3] ++ cl ++ [RotoMode.toCode(mode), pageIndex * pageMultiple];

    command.message = message;
    command.onSuccess = {
      currentMode = mode;
      this.sendPendingDefaults;
    };
    this.serialHandler.write(command);
  }

  startConfigUpdate {
    var command = this.commands.at('START_CONFIG_UPDATE').value;
    this.serialHandler.write(command);
  }

  endConfigUpdate {
    var command = this.commands.at('END_CONFIG_UPDATE').value;
    this.serialHandler.write(command);
  }

  getCurrentSetup {
    var command = this.commands.at('GET_CURRENT_SETUP').value;
    command.onSuccess = { |cmd| currentSetupIndex = cmd.responseDecoder.setupIndex };
    this.serialHandler.write(command);
  }

  getSetup { |setupIndex|
    var command = this.commands.at('GET_SETUP').value;
    var cl = [0, 1];

    this.validateSetupIndex(setupIndex);

    command.message = [90, 2, 2] ++ cl ++ [setupIndex];
    this.serialHandler.write(command);
  }

  setSetup { |setupIndex|
    var command = this.commands.at('SET_SETUP').value;
    var cl = [0, 1];

    this.validateSetupIndex(setupIndex);

    command.message = [90, 2, 3] ++ cl ++ [setupIndex];
    command.onSuccess = {
      currentSetupIndex = setupIndex;
      this.sendPendingDefaults;
    };
    this.serialHandler.write(command);
  }

  setSetupName { |setupIndex, setupName|
    var command = this.commands.at('SET_SETUP_NAME').value;
    var cl = [0, 14];
    var formattedName;

    this.validateSetupIndex(setupIndex);

    formattedName = setupName.toNullTerminatedASCIIArray();
    command.message = [90, 2, 4] ++ cl ++ [setupIndex] ++ formattedName;
    this.writeConfigUpdate(command);
  }

  getKnobControlConfig { |setupIndex, controlIndex|
    var command = this.commands.at('GET_KNOB_CONTROL_CONFIG').value;
    var cl = [0, 2];

    this.validateSetupIndex(setupIndex);
    this.validateControlIndex(controlIndex);

    command.message = [90, 2, 5] ++ cl ++ [setupIndex, controlIndex];
    this.logger.logInfo(command.message);
    this.serialHandler.write(command);
  }

  getSwitchControlConfig { |setupIndex, controlIndex|
    var command = this.commands.at('GET_SWITCH_CONTROL_CONFIG').value;
    var cl = [0, 2];

    this.validateSetupIndex(setupIndex);
    this.validateControlIndex(controlIndex);

    command.message = [90, 2, 6] ++ cl ++ [setupIndex, controlIndex];
    this.serialHandler.write(command);
  }

  setControlKnobConfig { |rotoKnob|
    var command = this.commands.at('SET_KNOB_CONTROL_CONFIG').value;

    if (rotoKnob.class != RotoKnob) {
      Error("Argument must be a RotoKnob instance").throw;
    };

    command.message = rotoKnob.createMessage();

    this.writeConfigUpdate(command);
  }

  setControlSwitchConfig { |rotoSwitch|
    var command = this.commands.at('SET_SWITCH_CONTROL_CONFIG').value;

    if (rotoSwitch.class != RotoSwitch) {
      Error("Argument must be a RotoSwitch instance").throw;
    };

    command.message = rotoSwitch.createMessage();

    this.writeConfigUpdate(command);
  }

  // Wraps a command in START/END CONFIG UPDATE as a group, so a failure aborts the payload.
  // END is always sent so the device's config session is closed even if START or the payload fails.
  writeConfigUpdate { |command|
    var startCmd = this.commands.at('START_CONFIG_UPDATE').value;
    var endCmd = this.commands.at('END_CONFIG_UPDATE').value;

    endCmd.alwaysRun = true;

    this.serialHandler.writeGroup([startCmd, command, endCmd]);
  }

  validateSetupIndex { |setupIndex|
    var indexMin = 0;
    var indexMax = 63;

    // SI: 00 - 3F
    if (setupIndex.isInteger.not or: {setupIndex < indexMin} or: {setupIndex > indexMax}) {
      Error("setupIndex must be an integer between % and %.".format(indexMin, indexMax)).throw;
    };
  }

  validateControlIndex { |controlIndex|
    var indexMin = 0;
    var indexMax = 31;

    // CI: 00 - 1F
    if (controlIndex.isInteger.not or: {controlIndex < indexMin} or: {controlIndex > indexMax}) {
      Error("controlIndex must be an integer between % and %.".format(indexMin, indexMax)).throw;
    };
  }

  setControls {|knobs, switches|
    if (knobs.notNil) {
      if (knobs.isKindOf(Array).not or: { knobs.any(_.isKindOf(RotoKnob).not) }) {
        this.logger.logError("Argument knobs must be an Array of RotoKnob");
      };
    };

    if (switches.notNil) {
      if (switches.isKindOf(Array).not or: { switches.any(_.isKindOf(RotoSwitch).not) }) {
        this.logger.logError("Argument switches must be an Array of RotoSwitch");
      };
    };

    knobs.do({|knob|
      this.setControlKnobConfig(knob);
    });

    switches.do({|switch|
      this.setControlSwitchConfig(switch);
    });
  }

  // Sends a RotoSetup's control configs, and its setup name if it has one, then starts it listening
  // for incoming MIDI. A RotoSetup previously sent to the same setup stops listening (its busses are kept).
  // Values are reset to the spec defaults, and the controls move there once the configs are sent
  // if it's the current setup, otherwise the first time it's switched to.
  // Doesn't switch to the setup, see setSetup
  sendSetup { |rotoSetup|
    var previous;

    if (rotoSetup.isKindOf(RotoSetup).not) {
      this.logger.logError("Argument rotoSetup must be a RotoSetup");
    };

    // Needed to know whether to move the controls once the configs are sent, see sendPendingDefaults.
    // Queried here rather than in init: a command sent straight after the port opens can lock up ROTO's input
    if (currentMode.isNil) { this.getMode };
    if (currentSetupIndex.isNil) { this.getCurrentSetup };

    this.setControls(rotoSetup.knobs, rotoSetup.switches);
    if (rotoSetup.name.notNil) { this.setSetupName(rotoSetup.index, rotoSetup.name.asString) };

    previous = setups[rotoSetup.index];
    if (previous.notNil and: { previous !== rotoSetup }) { previous.unlisten };
    setups[rotoSetup.index] = rotoSetup;

    rotoSetup.listen(this.midiHandler);
    rotoSetup.reset;

    pendingDefaults.add(rotoSetup.index);
    this.serialHandler.sync({ this.sendPendingDefaults });
  }

  sendSetups { |rotoSetups, shouldClear = false|
    var indices;

    if (rotoSetups.isKindOf(Array).not or: { rotoSetups.any(_.isKindOf(RotoSetup).not) }) {
      this.logger.logError("Argument rotoSetups must be an Array of RotoSetup");
    };

    // RotoSetups on the same setup would overwrite each other's controls
    indices = rotoSetups.collect(_.index);
    if (indices.asSet.size != indices.size) {
      this.logger.logError("sendSetups: each RotoSetup must use a different setup");
    };

    if (shouldClear) {
      rotoSetups.do { |rotoSetup| this.clearMidiSetup(rotoSetup.index) };
    };

    rotoSetups.do { |rotoSetup| this.sendSetup(rotoSetup) };
  }

  clearMidiSetup {|setupIndex|
    var command = this.commands.at('CLEAR_MIDI_SETUP').value;
    var message;
    var cl = [0, 1];

    this.validateSetupIndex(setupIndex);

    message = [90, 2, 10] ++ cl ++ [setupIndex];

    command.message = message;
    this.writeConfigUpdate(command);
  }

  // controlType: \knob or \switch
  clearControlConfig { |setupIndex, controlType, controlIndex|
    var command = this.commands.at('CLEAR_CONTROL_CONFIG').value;
    var cl = [0, 3];

    this.validateSetupIndex(setupIndex);
    RotoControlType.validate(controlType, "clearControlConfig: controlType");
    this.validateControlIndex(controlIndex);

    command.message = [90, 2, 9] ++ cl ++ [setupIndex, RotoControlType.toCode(controlType), controlIndex];

    this.writeConfigUpdate(command);
  }
}
