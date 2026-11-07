(
~runColourTest = { |colour = 10, runs = 50, setup = 2, control = 6|
  Routine {
    var bad = 0;

    runs.do { |i|
      var name = "T" ++ i;
      var knob = RotoKnob(setup: setup, control: control, name: name, colour: colour);
      var get = ~rc.commands['GET_KNOB_CONTROL_CONFIG'].value;
      var dec = GetKnobControlConfigResponseDecoder();

      get.message = [90, 2, 5, 0, 2, setup, control];
      get.responseDecoder = dec;

      // START / SET / END, then GET: the queue keeps them in order
      ~rc.setControlKnobConfig(knob);
      ~rc.serialHandler.write(get);
      1.5.wait;

      if ((dec.state != \success) or: { dec.name != name } or: { dec.colour != colour }) {
        bad = bad + 1;
        ("FAIL run " ++ i ++ ": state=" ++ dec.state ++ " name=" ++ dec.name ++ " colour=" ++ dec.colour).postln;
      };
    };

    ("colour " ++ colour ++ ": bad " ++ bad ++ "/" ++ runs).postln;
  }.play;
};
)

~runColourTest.(10);   // frame contains 0x0A

// wait for the result, then the control run:
~runColourTest.(9);    // no 0x0A in the frame


(
~runModeTest = { |runs = 50, pageIndex = 0|
  Routine {
    var setFailed = 0, wrongMode = 0;

    runs.do { |i|
      var mode = RotoMode.symbols.wrapAt(i);   // \midi, \plugin, \mix
      var set = ~rc.commands['SET_MODE'].value;
      var get = ~rc.commands['GET_MODE'].value;

      set.message = [90, 1, 3, 0, 2, RotoMode.toCode(mode), pageIndex * 8];

      ~rc.serialHandler.write(set);
      ~rc.serialHandler.write(get);
      1.wait;

      if (set.responseDecoder.state != \success) {
        setFailed = setFailed + 1;
        ("SET FAIL run " ++ i ++ ": mode=" ++ mode ++ " state=" ++
          set.responseDecoder.state).postln;
      } {
        if ((get.responseDecoder.state != \success) or: { get.responseDecoder.mode != mode }) {
          wrongMode = wrongMode + 1;                                         ("WRONG MODE run " ++ i ++ ": sent=" ++ mode ++ " got=" ++ get.responseDecoder.mode
            ++ " state=" ++ get.responseDecoder.state).postln;
        };
      };
    };

    ("SET MODE: " ++ setFailed ++ "/" ++ runs ++ " set failures, "
      ++ wrongMode ++ "/" ++ runs ++ " wrong mode").postln;
  }.play;
};
)

~runModeTest.();


(
~runStepTest = { |runs = 20, setup = 2, control = 6|
  Routine {
    var bad = 0;

    runs.do { |i|
      // Unique per run so a stale readback can't pass; padded to the 12-char max
      var name = "S16-" ++ i;
      var stepNames = 16.collect { |j| ("R" ++ i ++ "S" ++ j ++ "XXXXXXXXXXXX").keep(12) };
      var knob = RotoKnob(
        setup: setup,
        control: control,
        name: name,
        colour: 5,
        hapticMode: \step,
        steps: stepNames
      );
      var get = ~rc.commands['GET_KNOB_CONTROL_CONFIG'].value;
      var dec = GetKnobControlConfigResponseDecoder();

      get.message = [90, 2, 5, 0, 2, setup, control];
      get.responseDecoder = dec;

      ~rc.setControlKnobConfig(knob);
      ~rc.serialHandler.write(get);
      2.wait;

      if (
        (dec.state != \success)
          or: { dec.name != name }
          or: { dec.hapticMode != \step }
          or: { dec.numSteps != 16 }
          or: { dec.steps != stepNames }
      ) {
        bad = bad + 1;
        ("FAIL run " ++ i ++ ": state=" ++ dec.state ++ " name=" ++ dec.name
          ++ " hapticMode=" ++ dec.hapticMode ++ " numSteps=" ++ dec.numSteps).postln;

        // Show which step names differ
        stepNames.do { |expected, j|
          var got = dec.steps !? { |names| names[j] };
          if (got != expected) { ("  step " ++ j ++ ": sent=" ++ expected ++ " got=" ++ got).postln };
        };
      };
    };

    ("16-step: bad " ++ bad ++ "/" ++ runs).postln;
  }.play;
};
)

~runStepTest.();
