RotoMIDIHandler {
  var rotoBusses;
  var rotoValues; //language side cache that could be used for patterns or non-local server setups
  var rotoActions; // chan -> ccNum -> Function/FunctionList, called with the 0.0-1.0 value
  var rotoMIDIsource;
  var rotoMIDIOut;

  *new {
    ^super.new.init();
  }

  init {
    // Don't re-init if other code has already done so
    if (MIDIClient.initialized.not) { MIDIClient.init };
    MIDIIn.connectAll;

    rotoBusses = IdentityDictionary.new;
    rotoValues = IdentityDictionary.new;
    rotoActions = IdentityDictionary.new;
    rotoMIDIsource = MIDIClient.sources.detect({ |item, i| item.name == "Roto-Control" });
    if (rotoMIDIsource.isNil) {
      Error("Roto-Control MIDI source not found. Is the controller connected?").throw
    };

    rotoMIDIOut = MIDIOut.newByName("Roto-Control", "Roto-Control", dieIfNotFound: true);
  }

  listen {
    // currently only handles coarse (0-127) values
    MIDIdef.cc(\roto, {
      arg val, ccNum, chan;
      var mappedVal = val.linlin(0, 127, 0.0, 1.0);
      // MIDIdef channels are 0-15, RotoKnob/RotoSwitch channels are 1-16
      var rotoChan = chan + 1;

      this.storeValue(rotoChan, ccNum, mappedVal);
      this.getBusForControl(rotoChan, ccNum).set(mappedVal);
      rotoActions[rotoChan] !? { |ccs| ccs[ccNum].value(mappedVal) };
    }, ccNum: nil, chan: nil, srcID: rotoMIDIsource.uid).permanent_(true);
  }

  stop {
    MIDIdef(\roto).free;
  }

  // chan is 1-16, matching RotoKnob/RotoSwitch.
  // Creates the bus on first request so synths can be mapped before the control is touched.
  getBusForControl {
    arg chan, ccNum;
    if (rotoBusses[chan].isNil) { rotoBusses[chan] = IdentityDictionary.new };
    if (rotoBusses[chan][ccNum].isNil) { rotoBusses[chan][ccNum] = Bus.control(Server.default, 1) };
    ^rotoBusses[chan][ccNum];
  }

  // Last received value (0.0-1.0) from a language-side cache, or nil if not yet received.
  // Unlike Bus.getSynchronous this works with any server.
  getValueForControl {
    arg chan, ccNum;
    if (rotoValues[chan].isNil) { ^nil };
    ^rotoValues[chan][ccNum];
  }

  storeValue {
    arg chan, ccNum, value;
    if (rotoValues[chan].isNil) { rotoValues[chan] = IdentityDictionary.new };
    rotoValues[chan][ccNum] = value;
  }

  // Register a function to be called with the 0.0-1.0 value whenever chan/ccNum is received
  addAction {
    arg chan, ccNum, func;
    if (rotoActions[chan].isNil) { rotoActions[chan] = IdentityDictionary.new };
    rotoActions[chan][ccNum] = rotoActions[chan][ccNum].addFunc(func);
  }

  removeAction {
    arg chan, ccNum, func;
    if (rotoActions[chan].isNil) { ^this };
    rotoActions[chan][ccNum] = rotoActions[chan][ccNum].removeFunc(func);
  }
}
