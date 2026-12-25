package app.latchkey.applock;

/** Reads the version number out of a release tag such as "v104". */
final class Release {
    private Release() {}

    /** @return the version code, or -1 if the tag is not one of ours */
    static int code(String tag) {
        if (tag == null || !tag.matches("v[0-9]{1,8}")) return -1;
        return Integer.parseInt(tag.substring(1));
    }
}
