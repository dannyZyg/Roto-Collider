~rc = RotoControl.new();

~rc.getMode

~rc.setLogLevel(\debug)

~rc.stop

~rc.getKnobControlConfig(2, 5)

~rc.getSetup(0)

~rc.clearControlConfig(2, \knob, 5)

~rc.setControls(
  [RotoKnob(setup: 2, control: 4, name: "KNOB 5", colour: 1, hapticMode: \centerIndent)]
)

~rc.clearMidiSetup(0)

~rc.setSetup(1)

// r.setups.fx.decayTime ?

(
~fx = RotoSetup(
  name: \fx,
  index: 0,
  defaults: (colour: 6),
  knobs: [
    \decay -> (spec: ControlSpec(0.01, 10, \exp, 0, 5)),
    \mix -> (spec: ControlSpec(0, 10, 4, 0, 5)),
    \pan -> (name: \pan, spec: \pan),
    \height -> [-1, 1, \lin, 1],
  ],
  switches: [
    \delayMute -> \toggle,
    \phasorMute -> \push,
    \octave -> [-1, 1, \lin, 1],
  ]
);

//~synth = RotoSetup(
//  name: \synth,
//  index: 1,
//  defaults: (colour: 66),
//  knobs: [
//    \decay -> (spec: ControlSpec(0.01, 10, \exp, 0, 5)),
//    \mix -> (spec: ControlSpec(0, 10, 4, 0, 5)),
//    \pan -> (name: \pan, spec: \pan),
//    \height -> [-1, 1, \lin, 1],
//  ],
//  switches: [
//    \delayMute -> \toggle,
//    \phasorMute -> \push,
//    \octave -> [-1, 1, \lin, 1],
//  ]
//);

~rc.sendSetups([~fx], shouldClear: true)
)


RotoSetup.numStepsFor([-1, 1, \lin, 1])


r = RotoSetup()

r.numStepsFor([-1, 1, \lin, 0.1].asSpec)

r.validateSpec(\test, [-1, 1, \lin, 0.1].asSpec)

~fx.pan.value

~fx[\decay].value

~fx[\mix].value
~fx[\octave].value

s.reboot

s.scope


(
~rc.setControls([
  RotoKnob.knob(setup: 2, control: 0, param: 0, colour: 60, name: "ab"),
  RotoKnob.knob(setup: 2, control: 1, param: 1, colour: 61, name: "cd"),
  RotoKnob.knob(setup: 2, control: 2, param: 2, colour: 41, name: "yy"),
  RotoKnob.knob(setup: 2, control: 3, param: 3, colour: 63, name: "ef"),
  RotoKnob.knob(setup: 2, control: 4, param: 4, colour: 64, name: "gh"),
  RotoKnob.knob(setup: 2, control: 5, param: 5, colour: 65, name: "ij"),
  RotoKnob.knob(setup: 2, control: 6, param: 6, colour: 66, name: "kl"),
  RotoKnob.step(setup: 2, control: 7, param: 7, colour: 67, name: "mn",
    steps: ["ye", "nah"]
  )
],
  [
    RotoSwitch.push(setup: 2, control: 0, name: "test", colour: 5, ledOnColour: 6)
  ]
);
)

(
~rc.setControls([
  RotoKnob.knob(setup: 2, control: 8,  param: 8, colour: 50, name: "op"),
  RotoKnob.knob(setup: 2, control: 9,  param: 9, colour: 51, name: "qr"),
  RotoKnob.knob(setup: 2, control: 10, param: 10, colour: 53, name: "st"),
  RotoKnob.knob(setup: 2, control: 11, param: 11, colour: 54, name: "uv"),
  RotoKnob.knob(setup: 2, control: 12, param: 12, colour: 55, name: "wx"),
  RotoKnob.knob(setup: 2, control: 13, param: 13, colour: 56, name: "yz"),
  RotoKnob.knob(setup: 2, control: 14, param: 14, colour: 57, name: "now i know"),
  RotoKnob.knob(setup: 2, control: 15, param: 15, colour: 57, name: "now i know"),
]);
)



~rc

~rc.info
~testCommand = RotoCommand.new("a", "b", "c", "d")
~testCommand.message

RotoKnob.new(
  hapticMode: \step,
  steps: [
    "one", "two", "Three", "Four",
    "one", "two", "Three", "Four",
  ],
  colorScheme: 82,
);

RotoKnob.new(
  hapticMode: \knob,
  indentPosition1: 15,
  indentPosition2: 10,
  colorScheme: 82,
);



(
RotoKnob.new(
  controlName: "Param!",
  hapticMode: \step,
  steps: [
    "one", "two", "three",
    "one", "two", "three",
    "one", "two", "three",
    "one", "two", "three",
    "one", "two", "three",
  ],
).createMessage;
)

RotoMode.fromCode(0)

~rc.getFirmwareVersion();

~rc.getMode();

~rc.setLogLevel('debug');

~rc.showColours()



(
~switches = [
  RotoSwitch(setup: 1, control: 0, name: "test", colour: 50)
];
)


~rc.setMode(\midi, 0);

~rc.setMode(\plugin, 0);

~rc.setMode(\mix, 0);

~rc.getMode();

~rc.setMode(\midi, 0);

~rc.serialHandler.readerRoutine.isPlaying

~rc.setLogLevel('debug')

~rc.serialHandler.singleWrite = false



MIDIOut.newByName("Roto-Control", "Roto-Control").control(0, 0, 120)

~rc.getSwitchControlConfig(0, 2)

~rc.getKnobControlConfig(0, 0)
