RotoParam {
  var <key;
  var <spec;
  var <config; // config is a RotoKnob or RotoSwitch
  var <>bus; // normalised value, on Server.default bus.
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
  }

  allocBus {
    bus = Bus.control(Server.default, 1);

    this.setBusRestoreBootAction();

    bus.set(spec.default);
  }

  setBusRestoreBootAction {
    // restore the bus if the server is rebooted
    bootAction = { this.allocBus; };
    ServerBoot.add(bootAction, Server.default);
  }

  isKnob { ^config.isKindOf(RotoKnob); }

  isSwitch { ^config.isKindOf(RotoSwitch); }

  channel { ^config.channel; }

  cc { ^config.param }

  // Mapped value; spec.default until the control is touched
  value {
    ^if (bus.isNil) { spec.default } { bus.getSynchronous };
  }

  normaliseParamVal { |val|
    ^val.linlin(config.minValue, config.maxValue, 0.0, 1.0)
  }

  listen { |midiHandlerArg|
    if (config.isNil) {
      Error("RotoKnob or RotoSwitch must be set before listening.").throw;
    };

    // Create a bus for this param - it may already exist from a setup hand over
    if (bus.isNil) { this.allocBus };

    this.unlisten;
    midiHandler = midiHandlerArg;

    midiHandlerAction = { |val|
      bus.set(spec.map(this.normaliseParamVal(val)));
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

  asControlInput {
    ^if(bus.isNil) { spec.default } { bus.asMap };
  }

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

  releaseBus {
    var released = this.bus;
    ServerBoot.remove(bootAction, Server.default);
    bus = nil;
    ^released;
  }
}
