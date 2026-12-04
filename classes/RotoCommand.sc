RotoCommand {
  var <>name;
  var <>code;
  var <>message;
  var <>responseDecoder;
  var <>group;      // Commands sharing a group are aborted together if one fails (see SerialHandler.writeGroup)
  var <>alwaysRun;  // If true, this command is still sent when its group is aborted (e.g. END CONFIG UPDATE)
  var <>onSuccess;  // { |command| }, called when the command completes successfully

  *new { |name = nil, code = nil, message = nil, responseDecoder = nil|
    ^super.newCopyArgs(name, code, message, responseDecoder, nil, false, nil);
  }
}
