# IBM PC/XT (5160)

The bundled **IBM PC/XT (5160)** preset starts an Intel 8088 at `FFFF:0000` and runs it at 4.773 MHz. It maps 640 KiB of conventional RAM backed by `byte-mem`, one 360 KiB floppy drive, an optional 10 MB fixed disk, an XT keyboard, and a PC speaker. The display defaults to an IBM CGA adapter with a 5153 monitor. Select MDA for an IBM 5151 monochrome monitor.

## What you need

| Media | Layout |
| --- | --- |
| System BIOS | Raw 8, 16, 32, 40, or 64 KiB ROM aligned at the top of the 1 MiB address space. GLaBIOS v0.4.2 `GLABIOS_0.4.2_8X.ROM` is the reference firmware. |
| PC DOS 2.x system diskette | Raw 368,640-byte bootable disk with 40 cylinders, two heads, nine 512-byte sectors per track, and cylinder/head/sector order. |
| Xebec fixed-disk ROM | Raw IBM Xebec option ROM with a valid `55 AA` header and checksum. The board maps it at `C8000h`. |
| 10 MB fixed disk | Raw 10,653,696-byte image with 306 cylinders, four heads, and 17 sectors per track. The first 512 bytes are the MBR. |

Supply your own PC DOS and Xebec ROM images. Download the 5160 build of GLaBIOS separately. [GLaBIOS releases](https://github.com/640-KB/GLaBIOS/releases/tag/v0.4.2)

## Boot PC DOS from floppy

1. Select **IBM PC/XT (5160)**.
2. Select **IBM PC/XT motherboard** in the device list, open its settings, and enter the system BIOS path. You can also name the ROM `xt-bios.bin` and place it in the working directory.
3. Select **PC floppy drive**. Open its settings, choose the disk size, and use **Browse** and **Mount** to select the PC DOS system image. Leave it write-protected for a boot check.
4. Open **IBM CGA / MDA display adapter**. Reset and run the computer. Click the monitor to give it keyboard focus.
5. After POST, respond to the date and time prompts. At `A>`, enter `VER` and `DIR`. The monitor should show the DOS version and directory.

For MDA, select **MDA** in the display adapter settings and reopen the machine before booting.

## Install PC DOS on the fixed disk

1. Prepare a new 10,653,696-byte raw image or use an existing image with the same geometry. For a new file on Linux, run `dd if=/dev/zero of=xt-fixed.img bs=512 count=20808 conv=excl`.
2. Set the Xebec option ROM in **IBM Xebec fixed-disk adapter** settings. Select **10 MB** in **PC fixed disk** settings, browse for the image, and clear write protection before mounting it. Reopen the computer to load the option ROM.
3. Boot the PC DOS system diskette and run `FDISK`. Create a DOS partition, make it active, and restart with the floppy still inserted. PC DOS 2.00 offers to allocate the whole disk and activate the partition in one step.
4. Run `FORMAT C: /S` from the PC DOS diskette and follow its prompts. Use an empty image for this step because formatting replaces existing contents.
5. Select the floppy drive and choose **Unmount**. Reset and run. The PC should boot from the fixed disk to `C>`.
6. Enter `ECHO PERSISTED > C:\PERSIST.TXT`. Close and reopen the computer, boot again, and run `TYPE C:\PERSIST.TXT`. The output should be `PERSISTED`.

The drive opens writable media with an exclusive lock and flushes completed writes to the image. Keep the same image path to retain files across runs.

The drive settings also offer 160, 180, and 320 KiB floppy layouts and 5, 15, and 25 MB Xebec geometries. Match the size to the raw image and reset after changing geometry so firmware probes the new drive. Use **Show device** on either disk controller to watch its current command, register state, and cylinder, head, and sector.

## Configuration and headless automation

The profile defaults live in [IBMPCXT5160.toml](../application/src/main/files/config/IBMPCXT5160.toml). Relative paths use the process working directory. Repeated `--set` options override a single run.

```bash
./emuStudio automation --no-gui --computer-name 'IBM PC/XT (5160)' \
  --set 'device:ibm-xt-board.firmwareFileName="xt-bios.bin"' \
  --set 'device:pc-floppy-drive.imageFileName="pcdos.img"' \
  --set 'device:pc-video.screenTextFileName="screen.txt"' \
  --set 'device:pc-video.screenFileName="screen.png"' \
  --waitmax 15000
```

Add `device:pc-xebec.firmwareFileName` and `device:pc-fixed-drive.imageFileName` to attach the fixed disk. Leave the floppy image path empty to test fixed-disk boot. For a different geometry, set the corresponding drive's `sectors` to the raw image size divided by 512. Supply an optional binary XT set-1 make/break scan-code file through `device:ibm-xt-board.keyboardFileName`. Set `keyboardDelayMillis` on the same device to start input after POST. The screen files contain the final visible guest frame when automation stops.

The packaged smoke check uses original redistributable firmware and a boot sector. It enters the hardware reset vector, initializes the display, reads the boot sector through the diskette controller and DMA, then accepts a scancode through the XT keyboard interrupt. It checks both CGA and MDA. Run it from the checkout.

```bash
./gradlew :application:test --tests '*PackagedAutomationTest'
```

## Plugin wiring

The CPU plugin supports `model = "8088"` or `model = "8086"`, with a four- or six-byte prefetch queue and the corresponding data bus width. The motherboard owns the XT keyboard, PPI, 20-bit memory map, port decoding, and bus wiring. The PIC, PIT, DMA controller, floppy adapter, Xebec adapter, raw disk drives, video, and speaker are separate CPU-independent plugins. An AT-class board can reuse components such as the primary PIC, DMA controller, and PIT and supply its own cascade, keyboard controller, and memory map.

The timing model uses Intel's instruction clocks, device clocks, transfer width, and prefetch. Cycle-exact behavior across the hardware trace corpus remains unverified. [Intel 8086 Family User's Manual](https://bitsavers.trailing-edge.com/components/intel/8086/9800722-03_The_8086_Family_Users_Manual_Oct79.pdf)

The CRT window uses [front-on recreations of the IBM 5153 and 5151 monitors](../plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/ASSETS.md) and VileR's bitmap-derived IBM CGA and MDA fonts.

### Hardware CPU tests

Download or check out the upstream corpora. Point Gradle at `v2_minimal/core` for the 8086 and `v2_binary` for the 8088. Either path works on its own. Keep the 8088 checkout layout so the runner can find `v2/metadata.json`, or copy that file next to the MOO files. [8086 corpus](https://github.com/SingleStepTests/8086#v2_minimal) · [8088 corpus](https://github.com/SingleStepTests/8088)

```bash
./gradlew :plugins:cpu:i8086-cpu:singleStepTest \
  -PsingleStep8086Dir=/path/to/8086/v2_minimal/core \
  -PsingleStep8088Dir=/path/to/8088/v2_binary
```

Add `-PsingleStepOpcode=40` to replay just `INC AX`, or use an opcode extension such as `F7.7`. The runner checks final registers, flags using upstream masks, and RAM. It reports the first mismatch per opcode file with the capture hash. Broader runs expose current CPU discrepancies, including word accesses at segment boundaries and undocumented opcode aliases.
