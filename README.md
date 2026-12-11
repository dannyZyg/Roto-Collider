# Roto-Collider

A [SuperCollider](https://supercollider.github.io/) Quark providing configuration-as-code (sclang) for [Roto-Control](https://www.melbourneinstruments.com/rotocontrol) by Melbourne Instruments.

- **Store your Roto-Control setups within your SuperCollider project/composition**
- **Update setups programmatically via code instead of via the ROTO-SETUP GUI**
- **Pair each knob or switch with a ControlSpec for simple parameter design, named usage and mapping**
- **Receive Roto-Control MIDI data seamlessly (14 bit supported)**

**Important things to know**:

- Before using, please backup all current configurations using the ROTO-SETUP app!
- So far only the MIDI configuration mode has been implemented, not the Plugin Mode.
- NRPN configurations can be sent to the device, but MIDI receive for these is not yet implemented
- MIDI values are written to a Bus and read back by the language synchronously - using non-local servers is not supported

There are two ways of configuring and updating controls:

1. [Configure using RotoKnob & RotoSwitch](#configuring-the-controls-via-rotoknob--rotoswitch) (for basic code as device configuration only - roll your own MIDI handling)
2. [Configure via `RotoSetup`](#configuring-the-controls-via-rotosetup) (lean configuration that also handles parameter design via `ControlSpec` and MIDI data - this is the suggested approach)

## Example

Here's a small example using the second approach to define some knobs and switches.

```supercollider
(
// create your main RotoControl object
~rc = RotoControl.new();

// define individual MIDI setups which will configure the physical controls on Roto-Control
~setup = RotoSetup(
  name: \mySetup, // changes the MIDI setup name
  index: 0, // setup number
  defaults: (colour: 6), // sets all controls to colour 6, but could be overridden per control
  knobs: [
    \freq   -> (colour: 9),                     // built-in \freq spec, own colour
    \cutoff -> (spec: [100, 8000, \exp]),
    \decay -> (spec: ControlSpec(0.01, 10, \lin, 0, 5)),
    \mix -> (spec: ControlSpec(0, 10, 4, 0, 5)),
    \dur -> (spec: ControlSpec(0.125, 1.0, \lin, 0.125, 0)), // will become a stepped knob (0 - 13)
    \modDepth -> [-1, 1, \lin, 1],  // another way of writing a stepped knob ([].asSpec)
    \pan -> \pan, // will use the default \pan spec (-1.0 - 1.0) and create a center indent
    \namedSteps -> (spec: [1, 3, \lin, 1, 1], steps: ["one", "two", "three"]), // define text labels for steps
  ],
  switches: [
    \delayMute -> \toggle, // will create a toggle switch
    \push -> \push, // will create a momentary switch
    \octave -> (spec: [-1, 1, \lin, 1, 0]), // will create a stepped switch
  ]
);

// update the device (clearing any control slots which are undefined above)
~rc.sendSetups([~setup], shouldClear: true);
)
```

See [Using values](#using-values) to see what to do with this next.

## Installation

### Via Quarks
1. Execute: `Quarks.install("https://github.com/dannyZyg/Roto-Collider");` or `Quarks.install("PATH_TO_LOCAL_DIR");` if already cloned.
2. Recompile the class library

### Manual Installation
1. Clone or download this repository.
2. Copy the contents to your SuperCollider Extensions directory: `Platform.userExtensionDir`.
3. Recompile the class library.

*Ensure your Roto-Control device is connected and the serial port is accessible before use (make sure ROTO-SETUP is closed).*

## Basic Setup

```supercollider
// Connect, finding the ROTO-CONTROL's serial port automatically (macOS only, via ioreg)
~rc = RotoControl.new;

// Or pass the port explicitly (other platforms, or to pick a specific device)
SerialPort.devices;  // list available ports
~rc = RotoControl.new("/dev/tty.usbmodemXXXX");

// Optional: set the log level (\debug, \info (default), \warn, \error)
// \debug also posts every raw response, useful when working on new commands
~rc.setLogLevel(\info);

// To test the connection you can query device status
~rc.getFirmwareVersion;  // Should post to console e.g. FW Version: 2.1.0 : (git commit) ae3bf1f
~rc.getMode;  // Should post to console e.g. RotoControl Mode: mode=midi page=0

// Switch mode and page (\midi: pages 0-3, \plugin: pages 0-7, \mix)
~rc.setMode(\midi, 0);
```

## Configuring the controls via RotoKnob & RotoSwitch

Use the following classes if you only want to update settings on the device and don't need the MIDI receive or `ControlSpec`s that come with `RotoSetup`.

### RotoKnob

Each haptic mode has its own convenience constructor, taking only the args that apply to that mode:

| Constructor | Haptic behaviour | Mode-specific args |
|---|---|---|
| `RotoKnob.knob` | Smooth 300° rotation | `indentPosition1`, `indentPosition2` (0-127, optional) |
| `RotoKnob.step` | N detented steps, each with a name | `steps` (2-16 strings) |
| `RotoKnob.centerIndent` | 300° rotation with a centre detent | — |


```supercollider
RotoKnob.step(setup: 0, control: 1, name: "Wave", steps: ["sin", "saw", "sqr", "tri"]);
RotoKnob.centerIndent(setup: 0, control: 2, name: "Pan");
RotoKnob.knob(setup: 0, control: 3, name: "Cutoff", controlMode: \cc14, colour: 50);
```

Or use `RotoKnob.new` and configure all options explicitly.

```supercollider
knob = RotoKnob.knob(
    setup: 0,            // Setup index (0-63)
    control: 0,          // Control index (0-31)
    controlMode: \cc7,   // \cc7 (default), \cc14, \nrpn7, \nrpn14
    channel: 1,          // MIDI channel (1-16)
    param: 7,            // CC parameter
    nrpnAddress: 0,      // NRPN modes only
    hapticMode: \knob,   // \knob, \step or \centerIndent
    minValue: 0,
    maxValue: 127,       // up to 16383 for 14-bit modes
    name: "Volume",      // up to 12 characters
    colour: 0            // Colour scheme (0-82)
);
```


### Switches

| Constructor | Haptic behaviour | Mode-specific args |
|---|---|---|
| `RotoSwitch.push` | Momentary | — |
| `RotoSwitch.toggle` | Latching | `steps` (none, or 2-16 strings) |


`RotoSwitch` takes the same common arguments as `RotoKnob`, plus `ledOnColour` and `ledOffColour` (0-82). `controlMode` additionally accepts `\programChange` and `\note`.

```supercollider
switch = RotoSwitch.toggle(setup: 0, control: 0, name: "Mute", ledOnColour: 5, ledOffColour: 0);
~rc.setControlSwitchConfig(switch);

RotoSwitch.push(setup: 0, control: 1, name: "Kick", controlMode: \note, param: 36);
```

### Setting multiple controls

```supercollider
(
// Define controls one by one
var knobs = [
  RotoKnob.step(setup: 1, control: 0, colour: 0, name: "Ctrl 0", steps: ["one", "two", "three", "four"]),
  RotoKnob.centerIndent(setup: 1, control: 1, colour: 1, name: "Ctrl 1"),
];

// Or try procedurally generating them
knobs = knobs ++ (2..8).collect { |i|
  RotoKnob.knob(setup: 1, control: i, colour: i, name: "Ctrl " ++ i, controlMode: \nrpn14)
};

var switches = [
  RotoSwitch.push(setup: 1, control: 0, name: "Trig", colour: 19, ledOnColour: 5, ledOffColour: 6),
  RotoSwitch.toggle(setup: 1, control: 1, name: "Toggle", colour: 51, ledOnColour: 7, ledOffColour: 8),
];

// Set controls will just send these to the device one-by-one
// Note that this will not deal with conflicting control values and will simply overwrite what was there before
~rc.setControls(knobs, switches);
)
```

## Configuring the controls via RotoSetup

A `RotoSetup` is a less verbose way of defining controls that marries the physical control configuration with a SC parameter that is ready to be consumed (via `ControlSpec`).

These specs map more directly onto the actual parameters you will use in SC, allowing you to think in ranges relating to music and sound rather than MIDI values. The idea here is that the physical properties of the control can be linked to the parameter design, without having to set them up in two different places - e.g. stepped parameters should have stepped controls automatically.

The values can then be used in `SynthDef`, patterns or generic code.

By evaluating the code below it performs a few actions under the hood for each control:

1. Maps the event keys to a `RotoKnob`/`RotoSwitch` object
2. Creates a `ControlSpec` for each entry
    - This can be inferred or explicitly defined to give a desired parameter range and curve
3. Starts a MIDI listener to receives incoming Roto-Control data
    - Each value is mapped to the `ControlSpec` range then written to a control bus for use in both language and server
4. Sends the control configurations to the device.

```supercollider
(
~setup = RotoSetup(
  index: 0,                                     // setup index (0-63)
  name: "MY SKETCH",                            // setup name, optional
  defaults: (colour: 5, ledOnColour: 14),       // optional, see below
  knobs: [
    \freq   -> (colour: 9),                     // built-in \freq spec, own colour
    \cutoff -> (spec: [100, 8000, \exp]),
    \res    -> [0, 1],
    \wave   -> ControlSpec(0, 3, step: 1),      // -> step knob, steps named "0".."3"
    \pan    -> \pan,                            // -1..1 -> centre indent knob
  ],
  switches: [
    \trig   -> \push,
    \mute   -> \toggle,
    \octave -> [-1, 1, \lin, 1],                // -> toggle cycling "-1", "0", "1"
  ]
);

~rc.sendSetup(~setup);   // send the setups (and name) to the device, and start listening for MIDI

~rc.setSetup(0);         // sendSetup doesn't switch to the setup, but you can programmatically change setups
)
```

Several can be sent at once:

```supercollider
~rc.sendSetups([~drums, ~synth]);
```

`~rc.setups` holds the last `RotoSetup` sent to each setup. Sending a new one to the same setup (e.g. re-evaluating its code) performs a transfer of busses from old to new setups occupying the same slots.

Each item is `key -> entry`. Order sets the control index (0-31: 0-7 is page 1, 8-15 page 2...), though positions can be overridden. Keys must be unique across knobs and switches.

Ways of specifying controls:

| Entry | Example | Spec |
|---|---|---|
| Spec name | `\cutoff -> \freq` | equivalent of `\freq.asSpec` - can use any of the [default specs from `Spec`](https://doc.sccode.org/Classes/Spec.html) (e.g. `\pan`, `\db`) |
| Array | `\res -> [0, 1]` | equivalent of `[0, 1].asSpec` |
| ControlSpec | `\wave -> ControlSpec(0, 3, step: 1)` | defined explicitly |
| Event | `\cutoff -> (spec: \freq, colour: 5)` | `spec` plus other device options |

Keys can't be the name of a RotoSetup method (e.g. `name`, `index`, `value`), since `~setup.key` is shorthand for `~setup[\key]`.

Event options: `spec`, `name` (defaults to the key), `colour`, `hapticMode`, `steps`. Without `spec` the key itself is looked up as a spec name, so `\freq -> (colour: 5)` uses the built-in `\freq` spec, and `\cutoff -> (colour: 5)` needs `Spec.add(\cutoff, ...)` first.

The haptic mode is chosen from the spec unless given:
- 2-16 discrete values (`step` > 0) -> `\step`, with steps named after the values
- symmetric around 0 (e.g. `\pan`) -> `\centerIndent`. The detent reads exactly the centre value
- otherwise -> `\knob`

Switch entries are `\push`, `\toggle`, a spec (a toggle; more than 2 discrete values cycle through named steps), or an Event with `hapticMode`, `spec`, `name`, `colour`, `ledOnColour`, `ledOffColour`, `steps`. The default switch spec is 0 or 1; a push sends 1 on press and 0 on release.

`defaults` applies `colour`, `ledOnColour` and `ledOffColour` to every control in the setup, overridden by an item's own Event entry. The LED colours only affect switches.

```supercollider
~rc.setSetupName(1, "my synthdef");
```

### Using values

```supercollider
~setup.cutoff                       // same as ~setup[\cutoff], completes in editors that list keys
~setup[\cutoff].value               // mapped value (spec default until touched)
~setup.values                       // Event of all current values

Pbind(\cutoff, ~setup[\cutoff])     // read on every event
Synth(\x, [\cutoff, ~setup[\cutoff]])  // mapped to the param's bus

Ndef(\x, { LPF.ar(Saw.ar([~setup[\freq].kr, ~setup[\freq].kr + 0.7]), ~setup[\cutoff].kr) * -8.dbamp }).play

~setup[\cutoff].bus                 // bus holding the mapped value

~setup[\trig].action = { |value, param| if (value > 0) { Synth(\kick) } };
```

## Cleanup
```supercollider
// Stop the connection and MIDI listening when done
~rc.stop;

// Remove a RotoSetup's MIDI actions and free its busses
~setup.free;
```


## Viewing Colors

You can reference the IDs of the available colours by opening a colour palette.

```supercollider
// Open color palette viewer
RotoControl.showColours;
```

![roto-control colours](./screenshots/roto-control-colours.png)

## Regarding AI

While AI was used sparingly for debugging, this program was largely written by hand and was by no means vibe-coded.

## Acknowledgments

- Mads Kjeldgaard [14 bit MIDI parsing](https://github.com/madskjeldgaard/cc14)
