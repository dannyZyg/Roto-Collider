ControlMode {
    const <cc7Bit = 0;
    const <cc14Bit = 1;
    const <nrpn7Bit = 2;
    const <nrpn14Bit = 3;
    const <programChange = 4;
    const <note = 5;

    *isCC {
        arg val;

        if ((val == cc7Bit) or: (val == cc14Bit)) {^true};

        ^false;
    }

    *isNRPN {
        arg val;

        if ((val == nrpn7Bit) or: (val == nrpn14Bit)) {^true};

        ^false;
    }

    *is7Bit {
        arg val;

        if ((val == cc7Bit) or: (val == nrpn7Bit)) {^true};

        ^false;
    }

    *is14Bit {
        arg val;

        if ((val == cc14Bit) or: (val == nrpn14Bit)) {^true};

        ^false;
    }
}
