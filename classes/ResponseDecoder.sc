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

GetKnobControlConfigResponseDecoder : GenericResponseDecoder {
  //A5 <RC SI CI CM CC CP NA:2 MN:2 MX:2 CN:0D CS HM IP1 IP2 HS SN:10*0D>
  //RC = Response code: SUCCESS (00), ERROR (all other values)
  //SI = Setup index: 00 – 3F
  //CI = Control index: 00 - 1F
  //CM = Control Mode: CC-7BIT (00), CC-14BIT (01), NRPN-7BIT (02), NRPN-14-BIT (03)
  //CC = Control channel: 01 - 10
  //CP = Control param
  //NA = Control Mode is NRPN: NRPN address
  //All other Control Modes this is unused, set to 0000
  //MN = Min value, set the MSB to 00 for 7-BIT mode
  //MX = Max value, set the MSB to 00 for 7-BIT mode
  //CN = Control name: 0D-byte NULL terminated ASCII string, padded with 00s if needed
  //CS = Colour scheme: 00 – 52 (see Appendix A)
  //HM = Haptic mode: KNOB_300 (00), KNOB_N_STEP (01), KNOB_300_CENTRE_INDENT (02)
  //IP1 = Indent position 1: 00 – 7F, FF if unused, only applies for KNOB_300
  //IP2 = Indent position 2: 00 – 7F, FF if unused, only applies for KNOB_300
  //HS = Haptic steps: 02 - 10, only applies for KNOB_N_STEP
  //SN = An array of 0x10 (16) x 0D-byte NULL terminated ASCII strings, each string padded with 00s if needed

  const nameLength = 13;
  const maxHapticSteps = 16; // HS max is 0x10

  var <data;
  var <setup, <control, <controlMode, <channel, <param;
  var <nrpnAddress, <minValue, <maxValue, <name;
  var <colour, <hapticMode, <indentPosition1, <indentPosition2;
  var <hapticSteps, <hapticStepNames;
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
      this.postConfig(true);
    };
  }

  parseData {
    // Indices are into data, i.e. the response with A5 and RC stripped
    setup           = data[0];
    control         = data[1];
    // Modes are decoded to the same symbols RotoKnob takes; unknown bytes are kept as numbers
    controlMode     = ControlMode.fromCode(data[2]) ?? { data[2] };
    channel         = data[3];
    param           = data[4];
    nrpnAddress     = this.combineMSBLSB(data[5], data[6]);
    minValue        = this.combineMSBLSB(data[7], data[8]);
    maxValue        = this.combineMSBLSB(data[9], data[10]);
    name            = this.bytesToString(data.copyRange(11, 11 + nameLength - 1));
    colour          = data[24];
    hapticMode      = RotoKnobHapticMode.fromCode(data[25]) ?? { data[25] };
    indentPosition1 = data[26];
    indentPosition2 = data[27];
    hapticSteps     = data[28];

    // SN is always 16 names long; only the first HS are meaningful
    hapticStepNames = hapticSteps.min(maxHapticSteps).collect { |i|
      var start = 29 + (i * nameLength);
      this.bytesToString(data.copyRange(start, start + nameLength - 1));
    };
  }

  combineMSBLSB { |msb, lsb|
    ^(msb << 8) | lsb;
  }

  bytesToString { |bytes|
    // Stop at the first NULL terminator
    var end = bytes.indexOf(0) ?? { bytes.size };
    ^String.newFrom(bytes.keep(end).collect(_.asAscii));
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
      "colour", colour,
      "hapticMode", hapticMode,
      "indents", [indentPosition1, indentPosition2],
      "hapticSteps", hapticSteps,
      "stepNames", hapticStepNames.collect(_.quote)
    ];
    var pairs = fields.clump(2).collect { |pair| pair[0] ++ "=" ++ pair[1].asString };

    multiLine = multiLine ? this.multiLine;

    if (multiLine) {
      ("Knob Config:\n" ++ pairs.collect { |pair| "  " ++ pair }.join("\n")).postln;
    } {
      ("Knob Config: " ++ pairs.join(" ")).postln;
    };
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
