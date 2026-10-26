// CM byte: CC-7BIT (00), CC-14BIT (01), NRPN-7BIT (02), NRPN-14-BIT (03), PROGRAM CHANGE (04), NOTE (05)
// Knobs only support the first four.
ControlMode : RotoEnum {
  *symbols {
    ^#[\cc7, \cc14, \nrpn7, \nrpn14, \programChange, \note];
  }

  *isCC { |mode|
    ^(mode == \cc7) or: { mode == \cc14 };
  }

  *isNRPN { |mode|
    ^(mode == \nrpn7) or: { mode == \nrpn14 };
  }

  *is7Bit { |mode|
    ^(mode == \cc7) or: { mode == \nrpn7 };
  }

  *is14Bit { |mode|
    ^(mode == \cc14) or: { mode == \nrpn14 };
  }
}
