RotoControl {
    const <supportedFirmwareVersion = '2.1.0';
    const <serialAPIVersion = '1.3';
    var <>logger;
    var <>commands;
    var <>serialHandler;
    var <>midiHandler;

    info {
        ("Supported ROTO-CONTROL Firmware Version: " ++ supportedFirmwareVersion).postln;
        ("Serial API Version " ++ serialAPIVersion).postln;
    }

    *new { |port|
        ^super.new.init(port);
    }

    init { |port|
        this.commands = Dictionary.with(*[
            'GET_FIRMWARE_VERSION' -> {
                RotoCommand.new(
                    name: "GET FW VERSION",
                    code: "2.1",
                    message: [90, 1, 1, 0, 0],
                    responseDecoder: GetFirmwareVersionResponseDecoder(),
                )
            },
            'GET_MODE' -> {
                RotoCommand.new(
                    name: "GET MODE",
                    code: "2.2",
                    message: [90, 1, 2, 0, 0],
                    responseDecoder: GetModeResponseDecoder(),
                )
            },
            'SET_MODE' -> {
                RotoCommand.new(
                    name: "SET MODE",
                    code: "2.3",
                    message: nil,
                    responseDecoder: GenericResponseDecoder(),
                )
            },
            'START_CONFIG_UPDATE' -> {
                RotoCommand.new(
                    name: "START CONFIG UPDATE",
                    code: "2.4",
                    message: [90, 1, 4, 0, 0],
                    responseDecoder: GenericResponseDecoder(),
                )
            },
            'END_CONFIG_UPDATE' -> {
                RotoCommand.new(
                    name: "END CONFIG UPDATE",
                    code: "2.5",
                    message: [90, 1, 5, 0, 0],
                    responseDecoder: GenericResponseDecoder(),
                )
            },
            'SET_SETUP_NAME' -> {
                RotoCommand.new(
                    name: "SET SETUP NAME",
                    code: "3.4",
                    message: nil,
                    responseDecoder: GenericResponseDecoder(),
                )
            },
            'SET_KNOB_CONTROL_CONFIG' -> {
                RotoCommand.new(
                    name: "SET KNOB CONTROL CONFIG",
                    code: "3.7",
                    message: nil,
                    responseDecoder: GenericResponseDecoder(),
                )
            },
            'SET_SWITCH_CONTROL_CONFIG' -> {
                RotoCommand.new(
                    name: "SET SWITCH CONTROL CONFIG",
                    code: "3.8",
                    message: nil,
                    responseDecoder: GenericResponseDecoder(),
                )
            },
        ]);

        this.logger = RotoLogger.getInstance();
        this.serialHandler = SerialHandler.new(port);
        this.serialHandler.start();

        this.midiHandler = RotoMIDIHandler.new();
        this.midiHandler.listen();

        ^this;
    }

    setLogLevel { |level|
        this.logger.setLevel(level);
    }

    stop {
        this.serialHandler.stop();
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
        this.serialHandler.write(command);
    }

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

    startConfigUpdate {
        var command = this.commands.at('START_CONFIG_UPDATE').value;
        this.serialHandler.write(command);
    }

    endConfigUpdate {
        var command = this.commands.at('END_CONFIG_UPDATE').value;
        this.serialHandler.write(command);
    }

    setSetupName { |setupIndex, setupName|
        var command = this.commands.at('SET_SETUP_NAME').value;
        var cl = [0, 14];
        var formattedName = setupName.toNullTerminatedASCIIArray();

        command.message = [90, 2, 4] ++ cl ++ [setupIndex] ++ formattedName;

        this.startConfigUpdate();
        this.serialHandler.write(command);
        this.endConfigUpdate();
    }

    setControlKnobConfig { |rotoKnob|
        var command = this.commands.at('SET_KNOB_CONTROL_CONFIG').value;

        if (rotoKnob.class != RotoKnob) {
            Error("Argument must be a RotoKnob instance").throw;
        };

        command.message = rotoKnob.createMessage();

        this.startConfigUpdate();
        this.serialHandler.write(command);
        this.endConfigUpdate();
    }

    setControlSwitchConfig { |rotoSwitch|
        var command = this.commands.at('SET_SWITCH_CONTROL_CONFIG').value;

        if (rotoSwitch.class != RotoSwitch) {
            Error("Argument must be a RotoSwitch instance").throw;
        };

        command.message = rotoSwitch.createMessage();

        this.startConfigUpdate();
        this.serialHandler.write(command);
        this.endConfigUpdate();
    }

    setControls {|knobs, switches|
       if (knobs.notNil) {
           if (knobs.isKindOf(Array).not or: { knobs.every(_.isKindOf(RotoKnob).not) } ) {
               this.logger.logError("Argument knobs must be an Array of RotoKnob");
           };
       };

       if (switches.notNil) {
           if (switches.isKindOf(Array).not or: { switches.every(_.isKindOf(RotoSwitch).not) } ) {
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
}
