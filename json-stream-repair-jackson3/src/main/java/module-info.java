/** Binds repaired JSON with Jackson 3. */
@SuppressWarnings("module") // the digit is the major version of Jackson
module jsonstream.jackson3 {
    requires transitive jsonstream;
    requires transitive tools.jackson.databind;

    exports jsonstream.jackson3;
}
