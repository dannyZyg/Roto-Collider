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
- **Batch Configuration**: Apply multiple knob settings at once.
- **Asynchronous Communication**: Serial I/O with timeouts, logging, and error handling.
- **Color Palette Viewer**: Use `RotoControl.showColours` to browse and identify color schemes.

So far only the MIDI configuration mode has been implemented.

## Usage

### Basic Setup

*Before using, please backup any current configurations you don't want to lose from within the ROTO-SETUP app*

```supercollider
// Find the desired serial port
Serial.ListDevices;

// Initialize with serial port
r = RotoControl.new("/dev/tty.usbserial-XXXX");

// Optional: Enable extra logging (\info, \debug, \warn)
r.setLogLevel(\info);

// To test the connection you can query device status
r.getFirmwareVersion;  // Should post to console e.g. FW Version: 2.1.0 : (git commit) ae3bf1f
r.getMode;  // Should post to console e.g. RotoControl Mode: [ MIDI ] - Page Index : 0.0
```

### Configuring the controls

```supercollider
r.setSetupName(1, "my synthdef");
```

Configure a single knob

```supercollider
// Create a knob configuration
knob = RotoKnob.new(
    setup: 0,          // Setup index (0-63)
    control: 0,        // Control index (0-31)
    controlMode: ControlMode.cc7Bit,
    channel: 1,        // MIDI channel (1-10)
    param: 7,          // CC parameter
    minValue: 0,
    maxValue: 127,
    name: "Volume",
    colour: 0,         // Color scheme (0-82)
    hapticMode: RotoKnobHapticMode.knob300
);

// Apply to device
r.setControlKnobConfig(knob);
```

Batch configure knobs

```supercollider
// Create knob configurations
knobs = [
    RotoKnob(setup: 1, control: 0, colour: 0, name: "Ctrl 0", hapticMode: 1, hapticStepNames: ["one", "two", "three", "four"]),
    RotoKnob(setup: 1, control: 1, colour: 1, name: "Ctrl 1", controlMode: 3),
    RotoKnob(setup: 1, control: 2, colour: 2, name: "Ctrl 2", controlMode: 3),
    RotoKnob(setup: 1, control: 3, colour: 3, name: "Ctrl 3", controlMode: 3),
    RotoKnob(setup: 1, control: 4, colour: 4, name: "Ctrl 4", controlMode: 3),
    RotoKnob(setup: 1, control: 5, colour: 5, name: "Ctrl 5", controlMode: 3),
    RotoKnob(setup: 1, control: 6, colour: 6, name: "Ctrl 6", controlMode: 3),
    RotoKnob(setup: 1, control: 7, colour: 7, name: "Ctrl 7", controlMode: 3),
];

// Batch apply to device
r.setControls(knobs);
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

### TODO

- [x] Flesh out this readme
- [ ] Support Button controls
- [ ] Better logging in RotoKnob
- [ ] SCDocs
- [ ] Retries on failed commands
