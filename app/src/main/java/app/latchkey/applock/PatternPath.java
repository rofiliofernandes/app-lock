package app.latchkey.applock;

/** The dots of a pattern in order, each a digit from 0 (top left) to 8 (bottom right). */
final class PatternPath {
    private final StringBuilder dots = new StringBuilder();

    boolean has(int dot) { return dots.indexOf(String.valueOf(dot)) >= 0; }
    int size() { return dots.length(); }
    int at(int i) { return dots.charAt(i) - '0'; }
    void clear() { dots.setLength(0); }

    /** Adds a dot, and first any unused dot the line passes straight over. */
    void add(int dot) {
        if (has(dot)) return;
        if (size() > 0) {
            int last = at(size() - 1);
            int rows = last / 3 + dot / 3, cols = last % 3 + dot % 3;
            if (rows % 2 == 0 && cols % 2 == 0) {
                int middle = rows / 2 * 3 + cols / 2;
                if (!has(middle)) dots.append(middle);
            }
        }
        dots.append(dot);
    }

    @Override public String toString() { return dots.toString(); }
}
