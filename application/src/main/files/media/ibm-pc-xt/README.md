# IBM PC/XT (5160)

`xt-bios.bin` is [GLaBIOS](https://github.com/640-KB/GLaBIOS) 0.4.2, a free BIOS for PC/XT
([GPL v3 or later](GLABIOS-LICENSE.txt)). The computer starts with it. To start a program or DOS, mount a floppy disk image
in drive A.

These ROMs cannot be distributed with emuStudio. Copy your own files to this directory:

- Original IBM BIOS, if you want it instead of GLaBIOS. Set its name in `firmware` of `ibm-xt-board`, e.g.
  `ibm-pc-xt/ibm-bios.bin`.
- ROM of the IBM Xebec fixed disk adapter, only for hard disks. Set its name in `option_rom` of `pc-disk`, e.g.
  `ibm-pc-xt/xebec.rom`.
