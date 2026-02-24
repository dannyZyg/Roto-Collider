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
        { receivedBytes == 3 } { mode = byte }
        { receivedBytes == 4 } {
          pageIndex = byte / 8;
          ("RotoControl Mode: [ " ++ RotoMode.getModeAsString(mode) ++ " ] - Page Index : " ++ pageIndex).postln;
        };
    }
}

