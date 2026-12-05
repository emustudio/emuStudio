# Altair 8800 front panel

In the bundled **MITS Altair8800** computer, select **Altair 8800 Front Panel** in the device list and click **Show device...**. The panel uses the Intel 8080 bus.

1. Set A15–A0 to the starting address and press **Examine**.
2. Set A7–A0 to the first byte and press **Deposit**.
3. Set A7–A0 to the next byte and press **Deposit next**. Repeat to enter the rest of the program.
4. Examine the starting address again, then press **Run** or **Single step**.

**Examine next** advances one address and displays the byte there. **Stop** pauses execution. **Reset** sets the CPU to address zero and keeps RAM intact. **Clear I/O** resets the devices. **Protect** blocks guest and panel writes until **Unprotect**. The upper eight address switches are also read by guest programs with `IN FFh`.

The `theme` setting accepts `original` for the MITS layout or `stylized` for an alternate face with RESET and HOLD indicators. Lamps show logical bus transfers and refresh about 31 times per second while the panel is visible. HOLD and HLDA stay dark with the bundled hardware. The panel power switch pauses the CPU and blanks the lamps. Powering the panel back on resets the CPU without clearing RAM.

[MITS Altair 8800 operator’s manual](https://vtda.org/docs/computing/MITS/MITS_Altari8800OperatorsManual_1975.pdf#page=31)
