# as-8080, as-z80

Assemblers of Intel 8080 and Zilog Z80. They are part of [emuStudio](https://www.emustudio.net/).

The documentation is in the user manual: [as-8080](https://www.emustudio.net/docuser/mits_altair_8800/index/#AS-8080),
[as-z80](https://www.emustudio.net/docuser/mits_altair_8800/index/#AS-Z80).

The project makes two plugins, `as-8080.jar` and `as-z80.jar`. They have the same classes, but different descriptors and
main classes. Package `asm` has everything the assemblers share: directives, expressions, evaluation and output formats.
What differs is in:

- `As8080Lexer.g4` and `AsZ80Lexer.g4`: mnemonics and registers. The parser accepts instructions of both dialects; the
  lexer of a `Dialect` decides which of them can occur.
- packages `asm.i8080` and `asm.z80`: plugin and command-line classes, and encoding of instructions

Tests in package `asm` run in both dialects, unless they do not depend on source code.
