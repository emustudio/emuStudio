# i8087-coprocessor

Numeric coprocessor Intel 8087 for computers with the 8086 or 8088 CPU. It is part of
[emuStudio](https://www.emustudio.net/).

The coprocessor plugs into the socket of the [IBM PC/XT motherboard](../ibm-xt-board). It runs concurrently with the CPU
and transfers its operands over the bus of the CPU. The window shows its registers and the register stack.

## Settings

| Name      | Description                                                                        |
|-----------|------------------------------------------------------------------------------------|
| `enabled` | If the coprocessor is installed in the socket (default true). Applied after restart. |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/i8087-coprocessor
