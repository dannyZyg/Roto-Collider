// MIDIdef channels are 0-15, Roto-Control channels are 1-16
// Take care to translate to the right channel in this class!

RotoMIDIAction {
  var <action = nil;
  var <channel;
  var <cc;
  var func;

  *new { |midiChannel, ccNum, actionFunc|
    ^super.new.init(midiChannel, ccNum, actionFunc)
  }

  init { |midiChannel, ccNum, actionFunc|
    channel = midiChannel;
    cc = ccNum;
    func = actionFunc;
  }

  // Override for each case
  shouldProcess { |ccNum, midiChannel|
    ^false;
  }

  // Override for each case
  // channel is 0-15 here
  process { |ccVal, ccNum, channel|  }
}

RotoMIDI7BitCcAction : RotoMIDIAction {
  var <action = \cc7;

  shouldProcess { |ccNum, midiChannel|
    ^(this.channel == midiChannel and: { this.cc == ccNum });
  }

  process { |ccVal, ccNum, channel|
    RotoLogger.getInstance.logDebug(
      "RotoMIDI7BitCcAction.process channel=% ccNum=% ccVal=% ".format(this.channel, this.cc, ccVal)
    );
    func.value(ccVal, ccNum, channel);
  }
}

RotoMIDI14BitCcAction : RotoMIDIAction {
  var <action = \cc14;
  var msb;
  var lsb;

  setMSB { arg byte;
    msb = byte;
    this.check;
  }

  setLSB { arg byte;
    lsb = byte;
    this.check;
  }

  shouldProcess { |ccNum, midiChannel|
    ^(this.channel == midiChannel and: { this.cc == ccNum  or: { (this.cc + 32) == ccNum } });
  }

  process { |ccVal, ccNum, channel| // channel is 0-15 here
    case
      { ccNum == cc } { this.setMSB(ccVal) }
      { ccNum == (cc + 32) } { this.setLSB(ccVal) }
  }

  check {
    var cc14BitVal;

    if(lsb.notNil and: { msb.notNil }) {
      cc14BitVal = (msb << 7 + lsb);
      func.value(cc14BitVal, cc, channel);

      RotoLogger.getInstance.logDebug(
        "RotoMIDI14BitCcAction.check channel=% ccNum=% ccVal=% ".format(
          this.channel,
          this.cc,
          cc14BitVal
        )
      );
      msb = nil;
      lsb = nil;
    };
  }
}

RotoMIDIHandler {
  classvar <>instance;

  // channel -> ccNum -> RotoMIDIAction, called with the raw MIDI cc value
  var midiActions;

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
    midiActions = IdentityDictionary.new;

    // Don't re-init if other code has already done so
    if (MIDIClient.initialized.not) { MIDIClient.init };

    rotoMIDIsource = MIDIClient.sources.detect({ |item, i| item.name == "Roto-Control" });
    rotoMIDIInIndex = MIDIClient.sources.detectIndex({|item, i| item.name == "Roto-Control" });

    if (rotoMIDIInIndex.isNil or: {rotoMIDIsource.isNil}) {
      Error("Roto-Control MIDI source not found. Is the controller connected?").throw
    };

    MIDIIn.connect(rotoMIDIInIndex);

    rotoMIDIOut = MIDIOut.newByName("Roto-Control", "Roto-Control", dieIfNotFound: true);
    rotoMIDIOut.latency = 0;
  }

  listen {
    MIDIdef.cc(\rotoControl, {
      arg val, ccNum, channel; // channel is 0-15 here

      // Call the action/callback function for this chan and cc, pass the raw incoming MIDI value
      midiActions[channel] !? midiActions[channel].do { |action|
        if (action.shouldProcess(ccNum, channel)) { action.process(val, ccNum, channel) };
      };

    }, ccNum: nil, chan: nil, srcID: rotoMIDIsource.uid).permanent_(true);

  }

  stop {
    MIDIdef(\rotoControl).free;
  }

  sendValue {
    arg channel, ccNum, value;
    RotoLogger.getInstance.logDebug(
      "MIDI out: channel(0-15)=% cc=% value=%".format(channel, ccNum, value)
    );
    rotoMIDIOut.control(channel, ccNum, value);
  }

  addAction {
    arg channel, ccNum, func, actionType;

    if (midiActions[channel].isNil) { midiActions[channel] = Array.new };

    // Register a function to be called with the raw midi cc value whenever chan/ccNum is received
    // Different receivers for different MIDI cc types
    case
      { actionType == \cc7 }  {
        midiActions[channel] = midiActions[channel].add(RotoMIDI7BitCcAction(channel, ccNum, func));
      }
      { actionType == \cc14 } {
        midiActions[channel] = midiActions[channel].add(RotoMIDI14BitCcAction(channel, ccNum, func));
      }
  }

  removeAction {
    arg channel, ccNum, actionType;
    var indexToRemove;

    if (midiActions[channel].isNil) { ^this };

    indexToRemove = midiActions[channel].detectIndex { |item, i|
      (ccNum == item.cc and: { actionType == item.action });
    };

    midiActions.removeAt(indexToRemove);
  }
}
