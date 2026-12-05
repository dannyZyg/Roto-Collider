// One spec on one knob or switch. Holds the last raw (0.0-1.0) value and a bus with the mapped value.
// Pbind(\cutoff, param) and Synth(\x, [\cutoff, param]) both work directly.
RotoParam {
  var <key, <spec, <config; // config is a RotoKnob or RotoSwitch
  var <raw; // last received 0.0-1.0 value, nil until the control is touched
  var <bus; // mapped value, on Server.default. Replaced on every server boot, see allocBus
  var <>action; // { |value, param| }, called with the mapped value on every change
  var handler, handlerAction, bootAction;

  *new { |key, spec, config|
    ^super.new.init(key, spec, config);
  }

  init { |argKey, argSpec, argConfig|
    key = argKey;
    spec = argSpec;
    config = argConfig;
    this.allocBus;
    bootAction = { this.allocBus; };
    ServerBoot.add(bootAction, Server.default);
  }

  // The server resets its bus allocator and bus values on boot, so the old index may be given
  // to something else. Allocate a fresh bus and restore the current value.
  // The old bus isn't freed, as its index now belongs to the new allocator.
  allocBus {
    bus = Bus.control(Server.default, 1);
    bus.set(this.value);
  }

  isKnob { ^config.isKindOf(RotoKnob); }

  isSwitch { ^config.isKindOf(RotoSwitch); }

  channel { ^config.channel; }

  cc { ^config.param }

  // Mapped value; spec.default until the control is touched
  value {
    ^if (raw.isNil) { spec.default } { spec.map(raw) };
  }

  listen { |argHandler|
    this.unlisten;
    handler = argHandler;
    raw = handler.getValueForControl(this.channel, this.cc) !? { |val| this.snap(val) };
    handlerAction = { |val|
      raw = this.snap(val);
      bus.set(this.value);
      action.value(this.value, this);
    };
    handler.addAction(this.channel, this.cc, handlerAction);
    bus.set(this.value);
  }

  unlisten {
    if (handler.notNil) {
      handler.removeAction(this.channel, this.cc, handlerAction);
      handler = nil;
    };
  }

  // Forget the last received value, so value is spec.default again until the control is touched.
  // Doesn't move the control on the device, see sendToDevice
  reset {
    raw = nil;
    handler !? { handler.storeValue(this.channel, this.cc, nil) };
    bus.set(this.value);
  }

  // Moves the control on the device to raw, or spec.default if untouched. Needs to be listening.
  // Push switches are skipped: they only send.
  sendToDevice {
    if (handler.isNil or: { this.isSwitch and: { config.hapticMode == \push } }) { ^this };
    handler.sendValue(this.channel, this.cc, raw ?? { spec.unmap(spec.default) });
  }

  // 7-bit CC has no exact centre: the centre indent sends 64, which is 64/127 not 0.5
  snap { |val|
    if ((config.hapticMode == \centerIndent) and: { (val * 127).round == 64 }) { ^0.5 };
    ^val;
  }

  kr { ^bus.kr }

  asMap { ^bus.asMap }

  asControlInput { ^this.asMap; }

  asStream { ^Routine { loop { this.value.yield; } } }

  asPattern { ^Pfunc { this.value; } }

  free {
    this.unlisten;
    ServerBoot.remove(bootAction, Server.default);
    bus.free;
  }

  printOn { |stream|
    stream << this.class.name << "(" << key << ": " << this.value << ")";
  }
}
