GenericResponseDecoder {
  var <>responseCode;
  var <>state;
  var <>receivedBytes;
  var <>numExpectedBytes;

  *new { |numExpectedBytes = 2|
    ^super.new.init(numExpectedBytes);
  }

  init { |numBytes = 2|
    receivedBytes = [];
    numExpectedBytes = numBytes;
    state = \waiting;
  }

  next { |byte|
    receivedBytes = receivedBytes.add(byte);

    // 1. Check Header Byte
    if (receivedBytes.size == 1) {
      if (byte != 165) {
        RotoLogger.getInstance.logErrorNonFatal("PROTOCOL ERROR: Expected 165, got: " ++ byte);
        state = \failed;
      };
      ^state;
    };

    // 2. Check Response Code
    if (receivedBytes.size == 2) {
      if (byte == 0) {
        // mark success if we aren't expecting more data
        if (numExpectedBytes == 2) { state = \success; };
      } {
        RotoLogger.getInstance.logErrorNonFatal("FAILURE: Received Error Code: " ++ byte);
        state = \failed;
      };
      ^state;
    };

    // 3. Process Data Bytes
    this.parseAdditionalByte(byte);

    // 4. Success if we have all the expected bytes
    if (receivedBytes.size == numExpectedBytes) {
      state = \success;
      this.printDebugInfo();
    };

    ^state;
  }

  reset {
    this.init(numExpectedBytes);
  }

  // Called by SerialHandler when the response times out. Fixed-length decoders fail;
  // override to complete a frame of unknown length.
  timedOut {
    state = \failed;
    ^state;
  }

  printDebugInfo {
    RotoLogger.getInstance.logDebug(
      "DEBUG RX frame (" ++ state ++ ", " ++ receivedBytes.size ++ " receivedBytes): "
        ++ receivedBytes.collect(_.asHexString(2)).join(" ")
    );
  }

  parseAdditionalByte { |byte|
    // No-op - to override if command expects additional bytes in the response
  }
}

// 3.1 GET CURRENT SETUP and 3.2 GET SETUP share a response: A5 <RC SI SN:0D>
GetSetupResponseDecoder : GenericResponseDecoder {
  const nameLength = 13;

  var <setupIndex, <setupName;
  var nameBytes;

  *new {
    // A5 + RC + SI + 13-byte name = 16 bytes
    ^super.new(numExpectedBytes: 3 + nameLength);
  }

  init { |numBytes|
    super.init(numBytes);
    nameBytes = List.new;
  }

  parseAdditionalByte { |byte|
    case
      { receivedBytes.size == 3 } { setupIndex = byte }
      { receivedBytes.size > 3 } {
        nameBytes.add(byte);
        if (receivedBytes.size == numExpectedBytes) {
          setupName = String.fromNullTerminatedASCIIArray(nameBytes);
          RotoLogger.getInstance.logInfo("MIDI Setup: " ++ setupIndex ++ " " ++ setupName.quote);
        };
      };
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
      { receivedBytes.size == 3 } { vx = byte }
      { receivedBytes.size == 4 } { vy = byte }
      { receivedBytes.size == 5 } { vz = byte }
      { receivedBytes.size >= 6 } {
        gitCommit.add(byte);
        if (receivedBytes.size == numExpectedBytes) {
          ("FW Version: " ++ vx ++ "." ++ vy ++ "." ++ vz ++
            " : (git commit) " ++ gitCommit.collect(_.asAscii).join).postln;
        };
      };
  }
}

GetModeResponseDecoder : GenericResponseDecoder {
  var <mode, <pageIndex;

  *new {
    ^super.new(numExpectedBytes: 4);
  }

  parseAdditionalByte { |byte|
    case
      { receivedBytes.size == 3 } { mode = RotoMode.fromCode(byte) ?? { byte } }
      { receivedBytes.size == 4 } {
        pageIndex = byte div: 8;
        ("RotoControl Mode: mode="++ mode ++ " page=" ++ pageIndex).postln;
      };
  }
}

// Decodes unsolicited notifications sent FROM ROTO (framed as 5A <type> <subType> <CL:2> [payload]).
// Calls action.(type, subType, payload) when a complete frame has been received.
NotificationDecoder {
  var <>state;
  var <>receivedBytes;
  var <>notifType;
  var <>notifSubType;
  var <>payloadLength;
  var <>payload;
  var <>action;

  *new { |action|
    ^super.new.init(action);
  }

  init { |anAction|
    action = anAction;
    this.reset;
  }

  reset {
    state = \waiting;
    receivedBytes = [];
    notifType = nil;
    notifSubType = nil;
    payloadLength = 0;
    payload = List.new;
  }

  next { |byte|
    receivedBytes = receivedBytes.add(byte);

    // Byte 1: start byte — must be 0x5A (90)
    if (receivedBytes.size == 1) {
      if (byte != 90) {
        RotoLogger.getInstance.logErrorNonFatal(
          "NOTIFICATION ERROR: Expected 0x5A, got: 0x" ++ byte.asHexString(2)
        );
        state = \failed;
      };
      ^state;
    };

    // Byte 2: command type
    if (receivedBytes.size == 2) {
      notifType = byte;
      ^state;
    };

    // Byte 3: command sub-type
    if (receivedBytes.size == 3) {
      notifSubType = byte;
      ^state;
    };

    // Byte 4: payload length MSB
    if (receivedBytes.size == 4) {
      payloadLength = byte << 8;
      ^state;
    };

    // Byte 5: payload length LSB
    if (receivedBytes.size == 5) {
      payloadLength = payloadLength | byte;
      // Zero-length payload — frame is already complete
      if (payloadLength == 0) {
        state = \success;
        action.(notifType, notifSubType, payload);
      };
      ^state;
    };

    // Bytes 6+: payload
    payload.add(byte);
    if (receivedBytes.size == (5 + payloadLength)) {
      state = \success;
      action.(notifType, notifSubType, payload);
    };

    ^state;
  }
}

// 3.5 GET KNOB CONTROL CONFIG and 3.6 GET SWITCH CONTROL CONFIG share a layout:
// A5 <RC SI CI CM CC CP NA:2 MN:2 MX:2 CN:0D CS x x x HS SN:10*0D>
// Only the three bytes after CS differ (knob: HM IP1 IP2, switch: LN LF HM); subclasses decode those.
GetControlConfigResponseDecoder : GenericResponseDecoder {
  const nameLength = 13;
  const maxHapticSteps = 16; // HS max is 0x10

  var <data;
  var <setup, <control, <controlMode, <channel, <param;
  var <nrpnAddress, <minValue, <maxValue, <name;
  var <colour, <numSteps, <steps;
  var <>multiLine;

  *new { |multiLine = false|
    // A5 + RC + 29 fixed data bytes + 16 step names = 239 bytes
    ^super.new(numExpectedBytes: 2 + 29 + (maxHapticSteps * nameLength)).multiLine_(multiLine);
  }

  init { |numBytes|
    super.init(numBytes);
    data = List.new;
  }

  parseAdditionalByte { |byte|
    // Buffer the data bytes and decode once the whole frame has arrived
    data.add(byte);

    if (receivedBytes.size == numExpectedBytes) {
      this.parseData;
      this.postConfig;
    };
  }

  parseData {
    // Indices are into data, i.e. the response with A5 and RC stripped
    setup           = data[0];
    control         = data[1];
    // Modes are decoded to the same symbols RotoKnob/RotoSwitch take; unknown bytes are kept as numbers
    controlMode     = ControlMode.fromCode(data[2]) ?? { data[2] };
    channel         = data[3];
    param           = data[4];
    nrpnAddress     = this.combineMSBLSB(data[5], data[6]);
    minValue        = this.combineMSBLSB(data[7], data[8]);
    maxValue        = this.combineMSBLSB(data[9], data[10]);
    name            = String.fromNullTerminatedASCIIArray(data.copyRange(11, 11 + nameLength - 1));
    colour          = data[24];
    this.parseTypeBytes(data[25], data[26], data[27]);
    numSteps        = data[28];

    // SN is always 16 names long; only the first HS are meaningful
    steps           = numSteps.min(maxHapticSteps).collect { |i|
      var start = 29 + (i * nameLength);
      String.fromNullTerminatedASCIIArray(data.copyRange(start, start + nameLength - 1));
    };
  }

  // Decodes the three control-type specific bytes after CS
  parseTypeBytes { |a, b, c|
    ^this.subclassResponsibility(thisMethod);
  }

  // [label, value, ...] pairs for the control-type specific fields, shown after colour
  typeFields {
    ^this.subclassResponsibility(thisMethod);
  }

  // e.g. "Knob Config"
  title {
    ^this.subclassResponsibility(thisMethod);
  }

  combineMSBLSB { |msb, lsb|
    ^(msb << 8) | lsb;
  }

  // multiLine: true posts one field per line; nil falls back to the instance's multiLine setting
  postConfig { |multiLine|
    var fields = [
      "setup", setup,
      "control", control,
      "controlMode", controlMode,
      "channel", channel,
      "param", param,
      "nrpnAddress", nrpnAddress,
      "min", minValue,
      "max", maxValue,
      "name", name.quote,
      "colour", colour
    ] ++ this.typeFields ++ [
      "numSteps", numSteps,
      "steps", steps.collect(_.quote)
    ];
    var pairs = fields.clump(2).collect { |pair| pair[0] ++ "=" ++ pair[1].asString };

    multiLine = multiLine ? this.multiLine;

    if (multiLine) {
      (this.title ++ ":\n" ++ pairs.collect { |pair| "  " ++ pair }.join("\n")).postln;
    } {
      (this.title ++ ": " ++ pairs.join(" ")).postln;
    };
  }
}

// HM IP1 IP2
GetKnobControlConfigResponseDecoder : GetControlConfigResponseDecoder {
  var <hapticMode, <indentPosition1, <indentPosition2;

  parseTypeBytes { |hm, ip1, ip2|
    hapticMode      = RotoKnobHapticMode.fromCode(hm) ?? { hm };
    indentPosition1 = ip1;
    indentPosition2 = ip2;
  }

  typeFields {
    ^["hapticMode", hapticMode, "indents", [indentPosition1, indentPosition2]];
  }

  title {
    ^"Knob Config";
  }
}

// LN LF HM
GetSwitchControlConfigResponseDecoder : GetControlConfigResponseDecoder {
  var <ledOnColour, <ledOffColour, <hapticMode;

  parseTypeBytes { |ln, lf, hm|
    ledOnColour  = ln;
    ledOffColour = lf;
    hapticMode   = RotoSwitchHapticMode.fromCode(hm) ?? { hm };
  }

  typeFields {
    ^["ledOnColour", ledOnColour, "ledOffColour", ledOffColour, "hapticMode", hapticMode];
  }

  title {
    ^"Switch Config";
  }
}
