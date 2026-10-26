// CT byte in CONTROL LEARNED notifications: KNOB (00), SWITCH (01)
RotoControlType : RotoEnum {
  *symbols {
    ^#[\knob, \switch];
  }
}

// AM byte: MIDI (00), PLUGIN (01), MIX (02)
RotoMode : RotoEnum {
  *symbols {
    ^#[\midi, \plugin, \mix];
  }
}
