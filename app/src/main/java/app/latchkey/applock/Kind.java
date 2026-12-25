package app.latchkey.applock;

/** What backs up the fingerprint. The order is stored in settings, so only add to the end. */
enum Kind {
    PIN("PIN", "Enter your PIN", "4 to 8 digits."),
    PASSWORD("password", "Enter your password", "At least 4 letters, numbers or symbols."),
    PATTERN("pattern", "Draw your pattern", "Connect at least 4 dots.");

    final String word, ask, rule;

    Kind(String word, String ask, String rule) {
        this.word = word;
        this.ask = ask;
        this.rule = rule;
    }

    String title() { return Character.toUpperCase(word.charAt(0)) + word.substring(1); }
}
