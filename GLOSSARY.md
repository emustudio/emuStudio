# emuStudio Glossary

Use these terms in documentation, code comments, GitHub issues, and pull requests.

## Virtual computer

An emulated system made up of plugins. Always use **virtual computer** when referring to the system as a whole. For example, the Altair 8800 virtual computer has 8080 and Z80 computer configurations.

## Plugin

A compiler, CPU, memory, or device component in emuStudio. Use the specific type, such as **CPU plugin**, when it matters.

## Plugin JAR

The JAR file that packages an emuStudio plugin.

## Computer configuration

The definition of a virtual computer, including its name, selected plugins, plugin settings, and connections. Use **application settings** for preferences that apply to emuStudio as a whole.

## Computer config file

The file that stores a computer configuration. Use **computer config file** in prose and name TOML when explaining the file format or syntax.

## Plugin settings

The part of a computer configuration that applies to one specific plugin.

## Computer schema

The visual layout of a virtual computer's plugins and their connections.

## Machine control

Controls for starting, pausing, and stepping CPU execution, resetting the CPU or devices, and performing operations
while execution is paused.

## Virtual computer reset

A reset of the virtual computer's configured compiler, memory, devices, and CPU.

## CPU reset

Restoring CPU state and setting the next instruction address. Use **reset the CPU** for this operation.

## Device reset

Restoring the configured devices to their initial operating state while preserving their I/O port attachments.
Use **reset devices** for this operation. The Altair front panel labels its switch **Clear I/O**.

## Device detachment

Removal of a device's attachment to a CPU I/O port. Use **detach all devices** when removing every port attachment.
