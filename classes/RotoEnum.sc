// Maps the symbols used in the public API to the byte values the serial API expects.
// Subclasses list their symbols in *symbols; a symbol's index is its byte value.
RotoEnum {
  *symbols {
    ^this.subclassResponsibility(thisMethod);
  }

  *includes { |symbol|
    ^this.symbols.includes(symbol);
  }

  // Symbol -> byte, for building messages
  *toCode { |symbol|
    ^this.symbols.indexOf(symbol);
  }

  // Byte -> symbol, for decoding responses; nil if the byte is unknown
  *fromCode { |code|
    ^this.symbols[code];
  }

  *symbolsAsString {
    ^this.symbols.collect { |symbol| "\\" ++ symbol }.join(", ");
  }

  // Throws unless symbol is one of this enum's symbols
  // context prefixes the error message
  *validate { |symbol, context|
    if (this.includes(symbol).not) {
      RotoLogger.getInstance.logError(
        context ++ " must be one of " ++ this.symbolsAsString
          ++ " (got: " ++ symbol.asCompileString ++ ")"
      );
    };
    ^symbol;
  }
}
