// MIDIdef channels are 0-15, Roto-Control channels are 1-16
// Take care to translate to the right channel in this class!

RotoMIDIHandler {
  classvar <>instance;

  // channel -> ccNum -> Function/FunctionList, called with the raw MIDI cc value
  var midi7BitActions;
  var midi14BitActions;

  var rotoMIDIsource;
  var rotoMIDIOut;

  *new {
    ^super.new.init();
  }

  *getInstance {
    if (instance.isNil) {
      instance = this.new();
    };
    ^instance;
  }

  init {
    var rotoMIDIInIndex = nil;
    midi7BitActions = IdentityDictionary.new;

    // Don't re-init if other code has already done so
    if (MIDIClient.initialized.not) { MIDIClient.init };

    rotoMIDIsource = MIDIClient.sources.detect({ |item, i| item.name == "Roto-Control" });
    rotoMIDIInIndex = MIDIClient.sources.detectIndex({|item, i| item.name == "Roto-Control" });

    if (rotoMIDIInIndex.isNil or: {rotoMIDIsource.isNil}) {
      Error("Roto-Control MIDI source not found. Is the controller connected?").throw
    };

    MIDIIn.connect(rotoMIDIInIndex);

    rotoMIDIOut = MIDIOut.newByName("Roto-Control", "Roto-Control", dieIfNotFound: true);

    // MIDIOut defaults to 0.2s latency, for scheduling against the server. Move the knobs now.
    rotoMIDIOut.latency = 0;
  }

  listen {
    // currently only handles coarse (0-127) values
    MIDIdef.cc(\roto, {
      arg val, ccNum, channel; // channel is 0-15 here

      // Call the action/callback function for this chan and cc, pass the raw incoming MIDI value
      midi7BitActions[channel] !? { |ccs| ccs[ccNum].(val) };

    }, ccNum: nil, chan: nil, srcID: rotoMIDIsource.uid).permanent_(true);
  }

  stop {
    MIDIdef(\roto).free;
  }

  sendValue {
    arg channel, ccNum, value;
    RotoLogger.getInstance.logDebug(
      "MIDI out: channel(0-15)=% cc=% value=%".format(channel, ccNum, value)
    );
    rotoMIDIOut.control(channel, ccNum, value);
  }

  // Register a function to be called with the raw midi cc value whenever chan/ccNum is received
  addAction {
    arg channel, ccNum, func;

    if (midi7BitActions[channel].isNil) { midi7BitActions[channel] = IdentityDictionary.new };
    midi7BitActions[channel][ccNum] = midi7BitActions[channel][ccNum].addFunc(func);
  }

  removeAction {
    arg channel, ccNum, func;
    if (midi7BitActions[channel].isNil) { ^this };
    midi7BitActions[channel][ccNum] = midi7BitActions[channel][ccNum].removeFunc(func);
  }
}
