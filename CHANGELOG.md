# Changelog

## 0.1.0 (unreleased)

First version.

- `JsonStreamParser`: incremental parsing and repair with `feed`, `snapshot` and `finish`.
- `JsonRepair`: the same engine for whole strings.
- `RepairOptions`: three presets, single kinds of repair to allow or disallow, policies for several
  top-level values, non-finite numbers and duplicate keys, and limits against hostile input.
- Adapters for Jackson 2 and Jackson 3.

Changed during review, before any release:

- The defaults make only lossless repairs. Input that is cut off, ambiguous or holds several values
  fails, unless `RepairOptions.lenient()` or `allow(...)` is used.
- New kinds `DISCARDED_DATA`, `TRUNCATED_INPUT` and `NONSTANDARD_WHITESPACE`. A last number that may
  be cut off is logged as `TRUNCATED_VALUE`. A literal that is cut off is dropped, no longer completed.
- Also lossy, and so refused by default: unknown escapes, `#` comments (`HASH_COMMENT`), comments that
  look like data, a leading `+`, `1 234`, and a quote after a number.
- One superfluous closing bracket at the very end is accepted and logged as `EXTRA_BRACKET`.
- `=` and `=>` after a key are read as a colon.
- `[1.5]` and `[2024]` in prose are values. `[1]` still counts as a citation, and the error says so.
- Default limits for the total and the string length: 4 Mi instead of 16 Mi and 8 Mi.
- The Jackson adapters keep the sign of `-0.0`.
- The build works on JDK 17, and a module built on its own includes the licence.
