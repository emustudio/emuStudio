# IBM PS/2 Model 55 SX (8555)

Research for an emuStudio virtual computer. IBM announced the **Personal System/2 Model 55 SX** on May 9, 1989. Its Intel 80386SX runs at 16 MHz with a 32-bit instruction set, 16-bit external data bus, and 24-bit physical address bus. Its expansion bus is 16-bit Micro Channel Architecture (MCA). The existing emuStudio CPU ticket mentions this exact machine. [IBM announcement 189-076][us] · [Intel 386SX data sheet][intel] · [emuStudio #191][cpu-issue]

Start with the **`8555-061`** as the reference configuration. It has one 2 MiB SIMM, a 1.44 MB floppy drive, a 60 MB integrated ESDI fixed disk, onboard VGA, and no math coprocessor or expansion cards. Pair it with the archived November 1988 IBM ROM. Its integrated disk I/O is visible in the ROM and can be checked against IBM’s Reference Disk and controller specification. The original owner’s machine type, planar revision, and ROM part numbers remain unknown. [IBM announcement 189-076][us] · [ROM archive][roms] · [IBM Reference Disk v1.05][refdisk] · [IBM storage interface specification][dasd]

## Models and configurations

| Machine type | Shipped memory and storage | Notes |
| --- | --- | --- |
| `8555-031` | 2 MiB, 30 MB fixed disk | US announcement specifies two 1 MiB SIMMs and a US launch list price of $3,895. IBM’s later service specifications identify the disk mechanism as ST-506. [US announcement][us] · [IBM support specifications][support] |
| `8555-061` | 2 MiB, 60 MB fixed disk | One 2 MiB SIMM with a second socket free. US launch list price $4,295. IBM identifies the disk mechanism as ESDI. [US announcement][us] · [IBM support specifications][support] |
| `8555-X31`, `8555-X61` | 2 MiB, 30 or 60 MB fixed disk | IBM’s regional announcement specifies one 2 MiB SIMM on both. [IBM announcement ZG89-0162, p. 2][emea] |
| `8555-R31`, `8555-R61` | 2 MiB, 30 or 60 MB fixed disk | Bank-teller configurations supplied with a 50-key keyboard. [IBM Personal Systems, 1989, issue 3, p. 55][teller] |
| `8555-041`, `8555-081` | 4 MiB, 40 or 80 MB fixed disk | June 1991 variants with higher-capacity, faster disks. Exact disk geometry remains unverified. [IBM Personal Systems, 1991, issue 4, p. 99][later] · [IBM maintenance parts list][parts] |
| `8555-LE0`, `8555-LT0` | 2 MiB at introduction, diskless | Model 55 LS network workstations with Ethernet or Token Ring respectively. Separate firmware. [IBM support specifications][support] · [ROM archive][roms] |

IBM’s US launch letter lists 1 and 2 MiB SIMMs, up to 4 MiB on the planar, and up to 16 MiB with channel memory. The later technical reference documents 4 MiB SIMMs and 8 MiB on the planar. The ROM and planar revision should therefore be part of each memory test configuration. IBM documents a reserved area at the full 16 MiB configuration. A 16 MiB physical address space suffices for the SX, even though its CPU has 32-bit linear addresses. [US announcement][us] · [IBM Model 55 Technical Reference, pp. 1-3–1-4 and 3-9–3-12][ram] · [Intel 386SX programmer’s reference][intel-prm]

IBM shipped a desktop case with a 90 W power supply, external keylock, and IBM Enhanced Keyboard. The technical reference lists the chassis as 406 × 397 × 102 mm (width × depth × height) and 8.64 kg with a fixed disk. [US announcement][us] · [IBM Model 55 Technical Reference, p. 1-7][physical]

## Hardware visible to software

| Component | Behavior to model | Reference |
| --- | --- | --- |
| CPU and reset | Real-address, protected, and virtual 8086 modes, with 386 segmentation and paging. The SX first fetches at physical `0xFFFFF0`. The initial hidden CS base persists until CS is reloaded. | [Intel data sheet, reset][intel-reset] · [Intel programmer’s reference][intel-prm] |
| Math coprocessor | Optional 80387SX socket. The coprocessor runs at the CPU clock. | [IBM Model 55 Technical Reference, p. 3-3][planar] |
| Firmware and RAM | At power-on the 128 KiB ROM appears at `0x0E0000–0x0FFFFF` and `0xFE0000–0xFFFFFF`. POST shadows the low window in RAM using planar POS. Conventional RAM occupies the first 640 KiB, VGA has `0x0A0000–0x0BFFFF`, and channel ROM space is `0x0C0000–0x0DFFFF`. POS can remap up to 256 KiB from the upper-memory hole above the last full block of planar RAM. | [IBM Model 55 Technical Reference, pp. 2-8–2-10 and 3-9–3-11][ram] |
| Planar and MCA | Three physical 16-bit slots, one with an auxiliary video extension. The fourth logical slot is the integrated disk connector. POS setup uses feedback at `0x91`, planar and video selection at `0x94`, slot selection and channel reset at `0x96`, and the selected device’s registers at `0x100–0x107`. Planar POS `0x102` controls onboard I/O and `0x103–0x105` control memory detection and mapping. The archived Reference Disk identifies the base configuration as `FBFF`. | [IBM Model 55 Technical Reference, §§1–3][pos] · [IBM Setup specification][setup] · [IBM Reference Disk v1.05, `PFBFF.ADF`][refdisk] |
| Interrupts and DMA | Two cascaded, level-sensitive interrupt controllers at `0x20/0x21` and `0xA0/0xA1`. Eight independent DMA channels, legacy and extended programming, and central arbitration at `0x90`. Floppy uses IRQ6 and DMA channel 2. The integrated disk uses IRQ14 and configurable MCA arbitration. | [IBM Model 55 Technical Reference, pp. 1-4–1-5 and 3-4–3-7][io] · [IBM Reference Disk v1.05, `@DF9F.ADF`][refdisk] |
| Timer, speaker, A20 and NMI | System timer channel 0, speaker tone on channel 2, and watchdog channel 3. Port `0x61` controls speaker and parity/channel-check state. Port `0x92` provides fast A20 on bit 1 and a CPU reset request on bit 0’s rising edge. RTC index port `0x70` also masks NMI. | [IBM Model 55 Technical Reference, pp. 1-4–1-5 and 3-13–3-25][rtc] |
| RTC and configuration | Clock and 64 bytes of battery-backed CMOS at `0x70/0x71`. The board’s CBIOS configuration table reports model/submodel `F8/0C` for Type 1 and `F8/1E` for Type 2. IBM documents an extra 2 KiB battery-backed extension on Type 2. Pin the NVRAM layout and BIOS identity together. | [IBM Model 55 Technical Reference, pp. 1-3–1-4 and 3-13–3-14][identity] |
| Keyboard, mouse and other ports | Bidirectional 8042-family controller at `0x60/0x64`, with separate PS/2 keyboard and auxiliary pointing-device connectors. Onboard RS-232C serial and parallel ports are selectable through POS. IBM documents a serial FIFO-detection quirk on some boards. | [IBM Model 55 Technical Reference, pp. 1-4–1-5, 2-6–2-7 and 3-27][io] · [IBM Model 55 HITR supplement][supplement] |
| Video | Onboard Type 1 analog VGA and 256 KiB video RAM. Implement text and graphics modes with VGA register, DAC, memory-plane, and status behavior. Explicit smoke targets include POST text, planar graphics and mode `13h`. | [IBM Model 55 Technical Reference, pp. 1-4–1-5][io] · [IBM VGA hardware reference, §2][vga] |
| Floppy | Onboard Type 1 controller at `0x3F0–0x3F7`. The 3.5-inch drive supports 720 KiB and 1,440 KiB media, each 80 cylinders by two heads with 512-byte sectors. Support media change, write protection, and both data rates. | [IBM launch announcement][us] · [IBM Model 55 Technical Reference, pp. 1-5 and 3-8][io] · [IBM Reference Disk v1.05][refdisk] |

IBM documents 62.5 ns CPU clocks and zero, one, or two added wait states for planar RAM, depending on page state and access direction. Functional timing for POST, interrupts, DMA, and boot is a useful first milestone. Exact wait states and Micro Channel transfer timing can be measured separately. [IBM Model 55 Technical Reference, p. 1-6][timing]

### Integrated fixed disk

IBM’s US launch geometry yields the following nominal raw sizes. Guest-visible CHS and usable capacity need verification through the selected BIOS and controller. Controller commands address 512-byte blocks by zero-based relative block address (RBA). [IBM announcement 189-076][us] · [IBM DASD Storage Interface Specification, §9.2.1][dasd]

| Variant | Cylinders × heads × sectors | Sectors | Bytes |
| --- | ---: | ---: | ---: |
| `8555-031` | 615 × 4 × 25 | 61,500 | 31,488,000 |
| `8555-061` | 762 × 6 × 26 | 118,872 | 60,862,464 |

Use the integrated direct bus attachment controller’s **POS ID `DF9F`**, IRQ14, and primary I/O range `0x3510–0x3517` for the first target. IBM’s specification defines 16-bit command/status at `0x3510`, basic control/status at `0x3512`, attention/interrupt status at `0x3513`, and data at `0x3514`. `@DF9F.ADF` also offers a secondary range at `0x3518–0x351F`. Preserve a single word transaction on its 16-bit registers. [IBM DASD Storage Interface Specification, §2][dasd] · [IBM Reference Disk v1.05, `@DF9F.ADF`][refdisk]

IBM’s model-level I/O table also lists `0x01F0–0x01F8`. Static inspection of the November 1988 IBM ROM confirms a word read at `0x3510` (code at `0xF54D6`) and byte I/O at `0x3512` and `0x3513` (near `0xF546E`). The same ROM contains a separate `0x01F7` reference. Verify which paths POST and INT 13h actually take with each claimed ROM and drive pair. The January 1989 pair has different disk-related code and needs its own trace before it becomes a supported pairing. [IBM Model 55 I/O table][io] · [IBM ROM archive][roms]

The 86Box Model 55 SX implementation uses the November ROM pair, planar ID `FBFF`, and an integrated controller in the fourth logical slot. Its controller is a practical comparison for disk behavior. An 86Box report exposed a last-sector bug while OS/2 formatted an image, so test the final RBA and one-past-end explicitly. MAME records the same November chip hashes and flags its driver as incomplete. These are comparison sources. The register contract comes from IBM’s documentation and firmware. [86Box planar source][box-board] · [86Box disk source][box-disk] · [86Box issue #4442][box-bug] · [MAME PS/2 driver][mame]

## Firmware, setup and guest software

The two BIOS interfaces share the system ROM. CBIOS provides DOS-compatible services, and ABIOS provides interfaces used by OS/2. IBM’s documented first boot runs POST, then the Reference Disk’s configuration utility. The normal bootstrap tries drive A before the fixed disk, then offers a diskette prompt and ROM BASIC fallback. The service manual describes the F1 path after a POST error and the Reference Disk’s advanced diagnostics. [IBM US launch announcement][us] · [IBM BIOS interface reference][bios] · [IBM maintenance service, General Checkout][service]

| Verified artifact | Size and identity | SHA-256 of raw bytes |
| --- | --- | --- |
| IBM ROM rev. 0 | 131,072 B, interleave `33F8146` even and `33F8145` odd. Reset date `11/02/88`. | `22f90588b7cfb0009424f60a3ceb41642456362792ac3c8f917b7cd8f9d94945` |
| IBM ROM rev. 1 | 131,072 B, interleave `33F8102` even and `33F8103` odd. Reset date `01/07/89`. | `79d04cf7def8bdfe5afb9bb09335b9c1e997a08a7dba2ce9b52e416f142ad124` |
| IBM 55/65 Reference Disk v1.05 | `rf5565a.img`, 1,474,560 B, FAT12 with 18 sectors per track and two heads. Contains `@DF9F.ADF`, `PFBFF.ADF`, and planar and disk diagnostics. | `c88b238bff024249974bd5ea6edc89bb623c7f3a04dfd4880048bd3859ea81d6` |

Hashes were computed from the archive contents. Both interleaved ROMs have a far jump to `F000:E05B` at their reset entry. Use user-supplied IBM media for manual compatibility checks and project-authored fixtures for CI. The Reference Disk archive includes IBM’s System Programs license. [ROM archive and chip parts][roms] · [IBM Reference Disk v1.05][refdisk]

IBM lists DOS 3.30 and 4.00 and OS/2 1.1 Standard and Extended editions in the US announcement. IBM’s later AIX PS/2 1.3 hardware list includes the `8555-061`. For emuStudio, start with IBM DOS 4.00. OS/2 and Windows 3.1 enhanced mode are follow-up targets that exercise ABIOS or protected mode and virtual 8086 behavior beyond the first boot milestone. [US announcement][us] · [IBM AIX PS/2 hardware list][aix]

## emuStudio implementation impact

Compared with the IBM PC/XT computer configuration at `6570d23b6`. [IBM PC/XT computer config file](../application/src/main/files/config/IBMPCXT5160.toml)

The 386 CPU plugin owns its decoder, disassembler, register state, execution, timing, and debugger implementation. It must build and run independently of `i8086-cpu`. Use emuLib’s existing `CPUContext`, `MemoryContext`, and `DeviceContext` wherever they express the required behavior. Keep overlapping CPU operations close to the shape of `Context8086` if an extension is needed. Add the smallest context or interface-only bus extension only after identifying a required operation the existing contracts cannot express. [emuStudio context architecture](components.adoc) · [Existing `Context8086` API](../plugins/cpu/i8086-cpu/src/main/java/net/emustudio/plugins/cpu/i8086/api/Context8086.java)

Compose plugins through the computer configuration and existing emuLib contracts by default. Allow a direct plugin dependency only when it is essential or when the intended consumers share **more than 85%** of the relevant behavior. Limit any such dependency to context interfaces and record the reason in the implementation. Keep any shared bus contract independent of both CPU implementations.

| Current component | Work for the 55 SX |
| --- | --- |
| [`i8086-cpu`](../plugins/cpu/i8086-cpu) and [`as-8086`](../plugins/compiler/as-8086) | Track the standalone 386 CPU in [#191][cpu-issue]. The current CPU accepts 8086 or 8088 and requires a 1 MiB address space. Use separate Edigen definitions for 386 decoding and disassembly. Check operand and address-size prefixes, `0F` opcodes, ModR/M and SIB, faults, descriptor state, paging and virtual 8086. An assembler plugin can be a separate feature. |
| Math coprocessor | Model the 80387SX as a separate, optional device plugin, following the plugin boundary used by the PC/XT’s [`i8087-coprocessor`](../plugins/device/i8087-coprocessor). The 80387SX plugin owns x87 registers and execution. Check whether existing contexts can carry instruction handoff and status. The 386 CPU owns behavior when the coprocessor is absent. |
| [`byte-mem`](../plugins/memory/byte-mem) and the [8086 bus API](../plugins/cpu/i8086-cpu/src/main/java/net/emustudio/plugins/cpu/i8086/api/Context8086.java) | Evaluate the existing memory plugin as RAM backing through `MemoryContext`. The PS/2 board needs memory windows, aliasing, shadowing, and A20 handling. The 8086 bus API describes word I/O as adjacent byte operations. Verify that the 386 can express a single word transaction through the available contracts before adding a bus extension. |
| [`ibm-xt-board`](../plugins/device/ibm-xt-board), [`pc-pic`](../plugins/device/pc-pic), [`pc-dma`](../plugins/device/pc-dma), [`pc-pit`](../plugins/device/pc-pit), [`pc-speaker`](../plugins/device/pc-speaker) | Give the PS/2 planar its own device plugin. The XT board has its own switch and keyboard logic, a single edge-triggered PIC, and XT DMA. Reuse PIC, timer, and speaker behavior where applicable. Add the PS/2 cascade, level-triggered interrupts, DMA and arbitration, CMOS/RTC, and keyboard and mouse controller. |
| [`pc-floppy`](../plugins/device/pc-floppy) | Extend the existing plugin to support the PS/2 floppy controller behavior and 80-cylinder formats. Select the controller model, drive count, and per-drive media geometry in plugin settings. Configure one 3.5-inch drive for the 55 SX, with support for 720 KiB and 1,440 KiB images. |
| [`pc-disk`](../plugins/device/pc-disk) | Add the IBM integrated DBA controller as a selectable controller model in the existing plugin. Configure drive count, capacity, and geometry through plugin settings within the selected controller’s limits. The 55 SX uses one 60 MB drive. The PS/2 board routes its MCA I/O, interrupts, and DMA through the device context. |
| [`pc-video`](../plugins/device/pc-video) | Prefer the existing display plugin as the extension point for a selectable VGA model. Implement VGA register and video memory behavior within that model, alongside the existing CGA and MDA models. |

Supported computer configurations must describe hardware that could be connected and operated as configured. Allow compatible add-in cards, cables, and straightforward wiring changes. The computer configuration must represent any adapter that changes the bus or signal behavior. Check CPU-to-board and controller-to-board connections against the bus each exposes. Check drive count, geometry, and data rates against the selected controller and drive. Firmware support determines whether the drive can boot. A guest driver can provide access after boot. [IBM Model 55 Technical Reference, §§1–3][pos] · [Micro Solutions CompatiCard IV manual, §§4–6][compaticard]

A 1.44 MB floppy is plausible in an 8086- or 8088-class PC with a compatible high-density controller, a matching 3.5-inch drive, and appropriate BIOS support or a guest driver. Micro Solutions documented this class of upgrade for the IBM PC/XT with its CompatiCard IV. The stock XT controller supports 250 kbit/s. The high-density format requires 500 kbit/s. [IBM guide to the 5160][ibm-xt-floppy] · [Micro Solutions CompatiCard IV manual][compaticard] · [Phoenix System BIOS reference, diskette data rates][floppy-rates]

The 55 SX uses its own MCA planar. Intel’s historical 386 upgrade for the PC/XT used a dedicated Inboard 386/PC card and an 8088 socket cable. That retrofit is a separate virtual computer design. [IBM Model 55 Technical Reference, §§1–3][pos] · [Intel Inboard 386/PC installation manual, §3][inboard]

The project’s existing CPU tests show how to pin instruction fixtures. [SingleStepTests/80386][single-step] adds real-mode captures from an Intel 386EX. Use it for shared instructions and add targeted tests for SX reset, bus behavior, and protected-mode semantics. End-to-end tests can follow the existing [packaged IBM PC/XT tests](../application/src/test/java/net/emustudio/application/cmdline/PackagedAutomationTest.java), which use project-authored ROM and disk fixtures.

## GitHub ticket draft

### Emulate the IBM PS/2 Model 55 SX (8555)

Add an IBM PS/2 Model 55 SX virtual computer to emuStudio. Start with the 16 MHz `8555-061` configuration with 2 MiB RAM, onboard VGA, one 1.44 MB floppy drive, and one 60 MB integrated ESDI fixed disk. Depends on [#191, Implement Intel 80386 CPU][cpu-issue]. See the IBM Model 55 technical reference, IBM MCA setup and DASD specifications, and the pinned firmware and media above.

- [ ] Use a standalone 386 CPU plugin and prefer existing emuLib contexts. Justify any custom context by naming the operation the existing contracts cannot express. Justify any direct plugin dependency as essential or by showing that more than 85% of the relevant behavior is shared. Limit direct dependencies to context interfaces. Verify the 386 CPU builds and the PS/2 starts with the `i8086-cpu` plugin absent.
- [ ] Bundle a selectable computer configuration. Document how to supply the pinned ROM, attach media, run first-time setup, and reset the virtual computer. Expose inspection through normal machine control and debugger entry points.
- [ ] Use the existing `pc-floppy` and `pc-disk` plugin JARs in both the PC/XT and PS/2 computer configurations. Select controller models, drive counts, and media geometry or capacity through plugin settings. Verify the PS/2 configuration with one floppy drive that accepts both supported formats and one 60 MB DBA drive. Verify the existing PC/XT storage configuration still boots from floppy and fixed disk.
- [ ] Report incompatible CPU/board, controller/bus, and drive/media settings with a clear error. Cover 1.44 MB media on the PS/2 controller, a rejected 1.44 MB image on the stock XT controller, and rejection of a direct 386SX connection to the XT board. Allow a high-density XT configuration when its compatible controller and drive are modeled, with boot support determined by the selected firmware.
- [ ] Use a project-authored ROM to verify the reset fetch, both ROM windows, shadow switch, A20, POS selection, and device reset. Exercise cascaded interrupts and floppy and disk DMA. Cover the disk controller’s word I/O and final-sector boundary.
- [ ] Cold boot the pinned IBM ROM in desktop emuStudio. Show VGA POST output, accept keyboard input, and boot the IBM 55/65 Reference Disk from A:. Run Automatic Configuration, save the settings, restart the application, and complete POST with those settings intact.
- [ ] Boot IBM DOS 4.00 from floppy. Partition and format the fixed-disk image, transfer the system, remove the floppy, and boot from C:. Verify that a file written to C: survives another restart. Check the BIOS’s reported CHS and the controller’s reported block count against the selected image.
- [ ] Exercise PS/2 mouse input, standard VGA text and graphics, and the speaker. Cover packaged and headless startup with generated fixtures. Run `./gradlew :application:test --tests '*PackagedAutomationTest'` and the affected plugin tests.

The optional 80387SX is a follow-up device plugin. Verify that a guest detects and uses it when configured and that the base 55 SX still boots with the plugin absent. Other follow-ups include later ROMs and disk capacities, MCA expansion cards, additional RAM profiles, LAN/55 LS, serial and parallel peripherals, OS/2, Windows 3.1 enhanced mode, and cycle-level timing. Research verified the source documents and archived media bytes. Hardware execution and guest boots remain to be tested.

[us]: https://www.ardent-tool.com/8555/189-076.txt
[emea]: https://lastin.dti.supsi.ch/VET/sys/IBM/PS_2/8555/8555-Annuncio.pdf#page=2
[support]: https://www.ardent-tool.com/qtechinfo/GJAN-43VMV7.html
[teller]: https://www.bitsavers.org/pdf/ibm/pc/ps2/Personal_Systems_Technical_Journal/G325-5003-00_1989_Issue_03.pdf#page=73
[later]: https://www.ardent-tool.com/docs/psmag/PersonalSystems_1991_Issue_4_G325-5013-00.pdf#page=103
[parts]: https://ps-2.kev009.com/basil.holloway/boo-to-pdf/S15F_2195_02.pdf#page=32
[planar]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=35
[pos]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=21
[ram]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=41
[identity]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=13
[io]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=15
[rtc]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=45
[timing]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=16
[physical]: https://www.ardent-tool.com/docs/pdf/PS2_Model_55_Technical_Reference_Oct90.pdf#page=17
[supplement]: https://www.ardent-tool.com/docs/pdf/55SX_Supplement_for_HITR_Technical_Reference.pdf
[setup]: https://www.ardent-tool.com/docs/pdf/ibm_hitra04.pdf
[vga]: https://bitsavers.trailing-edge.com/pdf/ibm/pc/ps2/42G2193_PS2_Hardware_Interface_Technical_Reference_Video_Subsystems_Sep92.pdf
[dasd]: https://www.ardent-tool.com/docs/pdf/j_mcspec.pdf#page=10
[bios]: https://bitsavers.org/pdf/ibm/pc/ps2/15F0306_PS2_and_PC_BIOS_Interface_Technical_Reference_May88.pdf
[service]: https://ps-2.kev009.com/basil.holloway/boo-to-pdf/S15F_2195_02.pdf#page=5
[intel]: https://www.ardent-tool.com/CPU/docs/Intel/386/datasheets/240187-001.pdf
[intel-reset]: https://www.ardent-tool.com/CPU/docs/Intel/386/datasheets/240187-001.pdf#page=19
[intel-prm]: https://bitsavers.trailing-edge.com/components/intel/80386/1989_386SX_Processor_Programmers_Reference.pdf
[roms]: https://ardent-tool.com/firmware/system.html
[refdisk]: https://www.ardent-tool.com/disks/rf5565a.zip
[box-board]: https://github.com/86Box/86Box/blob/master/src/machine/m_ps2_mca.c
[box-disk]: https://github.com/86Box/86Box/blob/master/src/disk/hdc_esdi_mca.c
[box-bug]: https://github.com/86Box/86Box/issues/4442
[mame]: https://github.com/mamedev/mame/blob/master/src/mame/pc/ps2.cpp
[aix]: https://ps-2.kev009.com/moreaixps2/aix-supp-hw.html
[single-step]: https://github.com/SingleStepTests/80386
[cpu-issue]: https://github.com/emustudio/emuStudio/issues/191
[compaticard]: https://www.bitsavers.org/pdf/microSolutions/074-2_MicroSolutions_CompatiCard_IV_Users_Manual_May1990.pdf
[ibm-xt-floppy]: https://ardent-tool.com/docs/pdf/GC20-8210-00_A_Guide_to_IBM_Personal_Computers_Apr85.pdf#page=127
[floppy-rates]: https://www.vtda.org/books/Computing/Programming/SystemBIOSforIBMPC_XT_ATComputersandCompatibles_Phoenix.pdf#page=302
[inboard]: https://computermuseum.informatik.uni-stuttgart.de/ftp/mirrors/www.minuszerodegrees.net/manuals/Intel/Intel%20-%20Installing%20the%20Inboard%20386_PC%20Personal%20Computer%20Enhancement%20%281987%29.pdf#page=22
