+ String {
  toNullTerminatedASCIIArray {
    arg maxLength = 12; // Maximum content length before the final null terminator
    var byteList;
    var finalLength = maxLength + 1; // +1 for the mandatory final null terminator

    byteList = List.new;

    // Convert to ascii and truncate if the string is longer than maxLength.
    this.size.min(maxLength).do { |i|
      byteList.add(this.at(i).ascii);
    };

    // Pad with null characters (0x00) if the string content is shorter than maxLength.
    while {byteList.size < maxLength} {byteList.add(0)};

    byteList.add(0); // Add the integer 0 for the final null byte

    ^ byteList;
  }

  // Inverse of toNullTerminatedASCIIArray: decodes a NULL terminated, 00-padded ASCII field
  *fromNullTerminatedASCIIArray { |bytes|
    // Stop at the first NULL terminator
    var end = bytes.indexOf(0) ?? { bytes.size };
    ^this.newFrom(bytes.keep(end).collect(_.asAscii));
  }
}
