RotoCommand {
    var <>name, <>code, <>message, <>responseDecoder;

    *new { |name = nil, code = nil, message = nil, responseDecoder = nil|
        ^super.newCopyArgs(name, code, message, responseDecoder);
    }
}
