RotoLogger {
    classvar <>instance;
    classvar <>currentLevel = \info;
    classvar levels;

    *initClass {
        levels = IdentityDictionary[\debug -> 0, \info -> 1, \warn -> 2, \error -> 3];
    }

    *getInstance {
        if (instance.isNil) {
            instance = super.new();
        };
        ^instance;
    }

    setLevel { |level|
        if (levels.includesKey(level)) {
            currentLevel = level;
            this.logInfo("Log level set to: " ++ level);
        } {
            this.logError("Invalid log level: " ++ level ++ ". Use one of: " ++ levels.keys.asArray);
        };
    }

    shouldLog { |level|
        ^levels[level] >= levels[currentLevel];
    }

    formatMessage { |level, message|
        ^"[%] %".format(level.asString.toUpper, message);
    }

    logDebug { |message|
        if (this.shouldLog(\debug)) { Post << this.formatMessage(\debug, message) << Char.nl; };
    }

    logInfo { |message|
        if (this.shouldLog(\info)) { Post << this.formatMessage(\info, message) << Char.nl; };
    }

    logWarn { |message|
        if (this.shouldLog(\warn)) { Post << this.formatMessage(\warn, message) << Char.nl; };
    }

    logError { |message|
        Error(message).throw;
    }

    logErrorNonFatal { |message|
        Post << this.formatMessage(\error, message) << Char.nl;
    }
}
