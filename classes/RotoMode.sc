RotoMode {
    const <midi = 0;
    const <plugin = 1;
    const <mix = 2;

    *getModeAsString {|mode|
        if (mode == this.midi) {
            ^"MIDI";
        };
        if (mode == this.plugin) {
            ^"PLUGIN";
        };
        if (mode == this.mix) {
            ^"MIX";
        };
    }
}
