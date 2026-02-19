RotoMIDIHandler {
    var rotoBusses;
    var rotoMIDIsource;
    var rotoMIDIOut;

    *new {
        ^super.new.init();
    }

    init {
        MIDIClient.init;
        MIDIIn.connectAll;

        rotoBusses = IdentityDictionary.new;
        rotoMIDIsource = MIDIClient.sources.detect({ |item, i| item.name == "Roto-Control" });
        if (rotoMIDIsource.isNil) { Error("Roto-Control MIDI source not found. Is the controller connected?").throw };

        rotoMIDIOut = MIDIOut.newByName("Roto-Control", "Roto-Control", dieIfNotFound: true);
    }

    listen {
        // currently only handles coarse (0-127) values
        MIDIdef.cc(\roto, {
            arg val, ccNum, chan;
            var mappedVal = val.linlin(0, 127, 0.0, 1.0);

            // Add a new bus if it does not already exist for this channel/cc combo
            if (rotoBusses[chan].isNil) { rotoBusses[chan] = IdentityDictionary.new };
            if (rotoBusses[chan][ccNum].isNil) { rotoBusses[chan][ccNum] = Bus.control(Server.default, 1) };

            rotoBusses[chan][ccNum].set(mappedVal);
        }, ccNum: nil, chan: nil, srcID: rotoMIDIsource.uid).permanent_(true);
    }

    getBusForControl {
        arg chan, ccNum;
        if (rotoBusses[chan].isNil) { ^nil };
        ^rotoBusses[chan][ccNum];
    }


}
