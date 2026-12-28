/** Binds repaired JSON with Jackson 2. */
@SuppressWarnings("module") // the digit is the major version of Jackson
module jsonstream.jackson2 {
    requires transitive jsonstream;
    requires transitive com.fasterxml.jackson.databind;

    exports jsonstream.jackson2;
}
