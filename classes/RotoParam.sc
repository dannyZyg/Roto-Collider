RotoParam {
  var <key;
  var <spec;
  var <config; // config is a RotoKnob or RotoSwitch
  var <bus; // normalised value, on Server.default bus.
  var midiHandler;
  var midiHandlerAction;
  var bootAction;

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
    bus.set(this.normaliseParamVal(spec.default));
  }

  isKnob { ^config.isKindOf(RotoKnob); }

  isSwitch { ^config.isKindOf(RotoSwitch); }

  channel { ^config.channel; }

  cc { ^config.param }

  // Mapped value; spec.default until the control is touched
  value {
    ^if (bus.isNil) { spec.default } { spec.map(bus.getSynchronous) };
  }

  normaliseParamVal { |val|
    ^val.linlin(config.minValue, config.maxValue, 0.0, 1.0)
  }

  listen { |midiHandlerArg|
    if (config.isNil) {
      Error("RotoKnob or RotoSwitch must be set before listening.").throw;
    };

    this.unlisten;
    midiHandler = midiHandlerArg;

    midiHandlerAction = { |val|
      bus.set(this.normaliseParamVal(val));
    };

    midiHandler.addAction(this.channel - 1, this.cc, midiHandlerAction, config.controlMode);
  }

  unlisten {
    if (midiHandler.notNil) {
      midiHandler.removeAction(this.channel - 1, this.cc, config.controlMode);
      midiHandler = nil;
    };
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
