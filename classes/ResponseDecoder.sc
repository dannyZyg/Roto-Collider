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
      ^state;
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
      ^state;
    };

    // 3. Process Data Bytes
    this.parseAdditionalByte(byte);
    if (receivedBytes == numExpectedBytes) { state = \success };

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
      { receivedBytes == 3 } { setupIndex = byte }
      { receivedBytes > 3 } {
        nameBytes.add(byte);
        if (receivedBytes == numExpectedBytes) {
          setupName = String.fromNullTerminatedASCIIArray(nameBytes);
          ("MIDI Setup: " ++ setupIndex ++ " " ++ setupName.quote).postln;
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

GetModeResponseDecoder : GenericResponseDecoder {
  var <mode, <pageIndex;

  *new {
    ^super.new(numExpectedBytes: 4);
  }

  parseAdditionalByte { |byte|
    case
      { receivedBytes == 3 } { mode = RotoMode.fromCode(byte) ?? { byte } }
      { receivedBytes == 4 } {
        pageIndex = byte div: 8;
        ("RotoControl Mode: [ " ++ mode ++ " ] - Page Index : " ++ pageIndex).postln;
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
    receivedBytes = 0;
    notifType = nil;
    notifSubType = nil;
    payloadLength = 0;
    payload = List.new;
  }

  next { |byte|
    receivedBytes = receivedBytes + 1;

    // Byte 1: start byte — must be 0x5A (90)
    if (receivedBytes == 1) {
      if (byte != 90) {
        ("NOTIFICATION ERROR: Expected 0x5A, got: 0x" ++ byte.asHexString(2)).postln;
        state = \failed;
      };
      ^state;
    };

    // Byte 2: command type
    if (receivedBytes == 2) {
      notifType = byte;
      ^state;
    };

    // Byte 3: command sub-type
    if (receivedBytes == 3) {
      notifSubType = byte;
      ^state;
    };

    // Byte 4: payload length MSB
    if (receivedBytes == 4) {
      payloadLength = byte << 8;
      ^state;
    };

    // Byte 5: payload length LSB
    if (receivedBytes == 5) {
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
    if (receivedBytes == (5 + payloadLength)) {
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
  var <colour, <hapticSteps, <hapticStepNames;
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

    if (receivedBytes == numExpectedBytes) {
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
    hapticSteps     = data[28];

    // SN is always 16 names long; only the first HS are meaningful
    hapticStepNames = hapticSteps.min(maxHapticSteps).collect { |i|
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
      "hapticSteps", hapticSteps,
      "stepNames", hapticStepNames.collect(_.quote)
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

// Posts the whole frame once the response times out (individual bytes are already
// logged by SerialHandler at debug level). Used for all commands at log level \debug.
DebugResponseDecoder : GenericResponseDecoder {
  var <bytes;

  init { |numBytes|
    super.init(numBytes);
    bytes = List.new;
  }

  next { |byte|
    // No length or protocol checks: just collect until the response times out (see timedOut)
    receivedBytes = receivedBytes + 1;
    bytes.add(byte);

    ^state;
  }

  timedOut {
    // Treat the frame as a success only if it starts with A5 00
    state = if ((bytes[0] == 165) and: { bytes[1] == 0 }) { \success } { \failed };

    (
      "DEBUG RX frame (" ++ state ++ ", " ++ bytes.size ++ " bytes): "
        ++ bytes.collect(_.asHexString(2)).join(" ")
    ).postln;

    ^state;
  }
}
