# SCRotoControl

A SuperCollider Quark providing configuration as code for [Roto-Control](https://www.melbourneinstruments.com/rotocontrol) by Melbourne Instruments.

- **Store your Roto-Control configuration within your SuperCollider project/composition**
- **Update configurations contextually via code**

## Installation

### Via Quarks
1. Open the SuperCollider IDE.
2. Execute: `Quarks.install("https://github.com/dannyZyg/SCRotoControl");` or `Quarks.install("PATH_TO_LOCAL_DIR");` if already cloned.
3. Recompile the class library (Language > Recompile Class Library).

### Manual Installation
1. Clone or download this repository.
2. Copy the contents to your SuperCollider Extensions directory: `Platform.userExtensionDir`.
3. Recompile the class library.

Ensure your Roto-Control device is connected and the serial port is accessible before use (make sure ROTO-SETUP is closed).

## Features

- **Device Querying**: Retrieve firmware version and current mode.
- **Knob Configuration**: Configure MIDI knobs with modes (CC/NRPN, 7/14-bit), channels, parameters, value ranges, names (up to 13 characters), color schemes (83 available), and haptic feedback (300-degree rotation, N-step with names, center indents).
- **Batch Configuration**: Apply multiple knob and switch settings at once.
- **Asynchronous Communication**: Serial I/O with timeouts, logging, and error handling.
- **Color Palette Viewer**: Use `RotoControl.showColours` to browse and identify color schemes.

So far only the MIDI configuration mode has been implemented, not the Plugin Mode.

## Usage

### Basic Setup

*Before using, please backup any current configurations you don't want to lose from within the ROTO-SETUP app*

```supercollider
// Connect, finding the ROTO-CONTROL's serial port automatically (macOS only, via ioreg)
r = RotoControl.new;

// Or pass the port explicitly (other platforms, or to pick a specific device)
SerialPort.devices;  // list available ports
r = RotoControl.new("/dev/tty.usbmodemXXXX");

// Optional: set the log level (\debug, \info (default), \warn, \error)
// \debug also posts every raw response, useful when working on new commands
r.setLogLevel(\info);

// To test the connection you can query device status
r.getFirmwareVersion;  // Should post to console e.g. FW Version: 2.1.0 : (git commit) ae3bf1f
r.getMode;  // Should post to console e.g. RotoControl Mode: [ midi ] - Page Index : 0

// Switch mode and page (\midi: pages 0-3, \plugin: pages 0-7, \mix)
r.setMode(\midi, 0);
```

### Configuring the controls

```supercollider
r.setSetupName(1, "my synthdef");
```

#### Knobs

Each haptic mode has its own constructor, taking only the args that apply to that mode:

| Constructor | Haptic behaviour | Mode-specific args |
|---|---|---|
| `RotoKnob.knob` | Smooth 300° rotation | `indentPosition1`, `indentPosition2` (0-127, optional) |
| `RotoKnob.step` | N detented steps, each with a name | `steps` (2-16 strings) |
| `RotoKnob.centerIndent` | 300° rotation with a centre detent | — |

All of them also take these common args (all optional):

```supercollider
knob = RotoKnob.knob(
    setup: 0,            // Setup index (0-63)
    control: 0,          // Control index (0-31)
    controlMode: \cc7,   // \cc7 (default), \cc14, \nrpn7, \nrpn14
    channel: 1,          // MIDI channel (1-16)
    param: 7,            // CC parameter
    nrpnAddress: 0,      // NRPN modes only
    minValue: 0,
    maxValue: 127,       // up to 16383 for 14-bit modes
    name: "Volume",      // up to 12 characters
    colour: 0            // Colour scheme (0-82)
);

r.setControlKnobConfig(knob);
```

```supercollider
RotoKnob.step(setup: 0, control: 1, name: "Wave", steps: ["sin", "saw", "sqr", "tri"]);
RotoKnob.centerIndent(setup: 0, control: 2, name: "Pan");
RotoKnob.knob(setup: 0, control: 3, name: "Cutoff", controlMode: \cc14, maxValue: 16383);
```

`RotoKnob.new` is still available and takes every arg, plus `hapticMode` (`\knob` (default), `\step`, `\centerIndent`).

#### Switches

| Constructor | Haptic behaviour | Mode-specific args |
|---|---|---|
| `RotoSwitch.push` | Momentary | — |
| `RotoSwitch.toggle` | Latching | `steps` (none, or 2-16 strings) |

Switches take the same common args as knobs, plus `ledOnColour` and `ledOffColour` (0-82). `controlMode` additionally accepts `\programChange` and `\note`.

```supercollider
switch = RotoSwitch.toggle(setup: 0, control: 0, name: "Mute", ledOnColour: 5, ledOffColour: 0);
r.setControlSwitchConfig(switch);

RotoSwitch.push(setup: 0, control: 1, name: "Kick", controlMode: \note, param: 36);
```

#### Batch configure

```supercollider
(
var knobs = [
  RotoKnob.step(
    setup: 1,
    control: 0,
    colour: 0,
    name: "Ctrl 0",
    steps: ["one", "two", "three", "four"]
  ),
  RotoKnob.centerIndent(setup: 1, control: 1, colour: 1, name: "Ctrl 1"),
] ++ (2..7).collect { |i|
  RotoKnob.knob(
    setup: 1,
    control: i,
    colour: i,
    name: "Ctrl " ++ i,
    controlMode: \nrpn14,
    maxValue: 16383
  )
};

var switches = [
  RotoSwitch.push(
    setup: 1,
    control: 0,
    name: "Trig",
    colour: 19,
    ledOnColour: 5,
    ledOffColour: 6
  ),
  RotoSwitch.toggle(
    setup: 1,
    control: 1,
    name: "Toggle",
    colour: 51,
    ledOnColour: 7,
    ledOffColour: 8
  ),
];

~rc.setControls(knobs, switches);
)
```

### Viewing Colors

You can reference the IDs of the available colours by opening a colour palette.

```supercollider
// Open color palette viewer
RotoControl.showColours;
```

![roto-control colours](./screenshots/roto-control-colours.png)

### Cleanup
```supercollider
// Stop the connection when done
r.stop;
```
