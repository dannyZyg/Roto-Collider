// HM byte for knobs: KNOB_300 (00), KNOB_N_STEP (01), KNOB_300_CENTRE_INDENT (02)
RotoKnobHapticMode : RotoEnum {
  *symbols {
    ^#[\knob, \step, \centerIndent];
  }
}

// HM byte for switches: PUSH (00), TOGGLE (01)
RotoSwitchHapticMode : RotoEnum {
  *symbols {
    ^#[\push, \toggle];
  }
}
