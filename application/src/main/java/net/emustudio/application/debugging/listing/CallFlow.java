/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Consumer;

@ThreadSafe
class CallFlow {
    private final static Logger LOGGER = LoggerFactory.getLogger(CallFlow.class);
    private final static int WAYPOINT_DISTANCE = 64;

    private final Decoder decoder;
    private final NavigableMap<Integer, Integer> flowGraph = new TreeMap<>();
    // Instructions found on the way from a known location, so the next search does not have to start so far. A change of
    // the memory or of a known location can move all instructions behind it.
    private final NavigableSet<Integer> waypoints = new TreeSet<>();
    private int longestInstructionSize = 1;

    CallFlow(Decoder decoder) {
        this.decoder = Objects.requireNonNull(decoder);
    }

    private int nextInstructionPosition(int location) {
        try {
            return location + decoder.decode(location).getLength();
        } catch (InvalidInstructionException e) {
            return location + 1;
        }
    }

    private int skipInstruction(int location) {
        try {
            return nextInstructionPosition(location);
        } catch (IndexOutOfBoundsException e) {
            return location + 1;
        }
    }

    synchronized void updateCache(int currentLocation) {
        try {
            int nextPosition = nextInstructionPosition(currentLocation);
            if (nextPosition - currentLocation > longestInstructionSize) {
                longestInstructionSize = nextPosition - currentLocation;
            }
            Integer prev = flowGraph.get(currentLocation);
            if (prev != null) {
                // jump over previous instruction chain until we get to the last one

                int originalPrev = prev;
                while (prev != null && prev < nextPosition) {
                    prev = flowGraph.get(prev);
                }
                if (prev != null && prev != nextPosition) {
                    // If the current instruction points to a different address than before
                    // and the previous instruction chain does not end in the new position, remove the whole chain
                    flowGraph.subMap(originalPrev, true, prev, true).clear();
                }
            }
            Integer oldPosition = flowGraph.put(currentLocation, nextPosition);
            if (oldPosition == null || oldPosition != nextPosition) {
                forgetWaypoints(currentLocation);
            }
        } catch (IndexOutOfBoundsException ignored) {
            // the location is not in the memory, or the instruction does not fit there
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not update call-flow cache", ex);
        }
    }

    /**
     * Will traverse instructions "knownFrom" (inclusive) up to "to" (exclusive).
     * <p>
     * The "knownFrom" has to be <= "to".
     *
     * @param knownFrom start location, inclusive.
     * @param to        stop location, exclusive.
     * @param consumer  action which will be taken for each found instruction, including start location.
     * @return the greatest instruction location (lastKnownFrom) satisfying lastKnownFrom < to
     */
    synchronized int traverseUpTo(int knownFrom, int to, Consumer<Integer> consumer) {
        if (knownFrom > to) {
            throw new IllegalArgumentException("from > to!");
        }

        int lastKnownFrom;
        do {
            lastKnownFrom = knownFrom;

            consumer.accept(lastKnownFrom);

            try {
                knownFrom = nextInstructionPosition(knownFrom);
            } catch (IndexOutOfBoundsException e) {
                break;
            }
            if (knownFrom - lastKnownFrom > longestInstructionSize) {
                longestInstructionSize = knownFrom - lastKnownFrom;
            }
        } while (knownFrom < to);
        return (knownFrom == to) ? knownFrom : lastKnownFrom;
    }

    synchronized void traverseForInstructionCount(int knownFrom, int count, Consumer<Integer> consumer) {
        for (int i = 0; i < count; i++) {
            int lastKnownFrom = knownFrom;

            try {
                knownFrom = nextInstructionPosition(knownFrom);
            } catch (IndexOutOfBoundsException e) {
                break;
            }
            if (knownFrom - lastKnownFrom > longestInstructionSize) {
                longestInstructionSize = knownFrom - lastKnownFrom;
            }
            if (lastKnownFrom == knownFrom) {
                break;
            }

            consumer.accept(knownFrom);
        }
    }

    synchronized void traverseBackForInstructionCount(int knownFrom, int count, Consumer<Integer> consumer) {
        for (int i = 0; i < count; i++) {
            Integer previousLocation = flowGraph.lowerKey(knownFrom);
            if (previousLocation == null) {
                break;
            }

            int nextLocation;
            try {
                nextLocation = nextInstructionPosition(previousLocation);
            } catch (IndexOutOfBoundsException e) {
                break;
            }
            if (nextLocation - previousLocation > longestInstructionSize) {
                longestInstructionSize = nextLocation - previousLocation;
            }

            consumer.accept(previousLocation);
            knownFrom = previousLocation;
        }
    }

    private int findGreatestPreviousLocation(int unknownLocation, SortedMap<Integer, Integer> knownLocations) {
        if (knownLocations.isEmpty() || knownLocations.firstKey() > unknownLocation) {
            Integer previousKnownLocation = flowGraph.lowerKey(unknownLocation);
            if (previousKnownLocation != null) {
                Integer waypoint = waypoints.lower(unknownLocation);
                int start = (waypoint == null) ? previousKnownLocation : Math.max(previousKnownLocation, waypoint);
                int[] last = {start};
                return traverseUpTo(start, unknownLocation, location -> {
                    if (location - last[0] >= WAYPOINT_DISTANCE) {
                        waypoints.add(location);
                        last[0] = location;
                    }
                });
            }
        }
        return knownLocations.isEmpty() ? unknownLocation : knownLocations.firstKey();
    }

    synchronized List<Integer> getLocations(int from, int to) {
        if (from > to) {
            throw new IllegalArgumentException("From (" + from + ") > to (" + to + ") !");
        }
        if (from < 0) {
            from = 0;
        }
        if (to < 0) {
            return Collections.emptyList();
        }

        SortedMap<Integer, Integer> knownInterval = flowGraph.subMap(from, true, to, true);
        List<Integer> locations = new ArrayList<>();

        int lastLocation = -1;
        if (!knownInterval.containsKey(from)) {
            from = findGreatestPreviousLocation(from, knownInterval);
            if (!knownInterval.isEmpty() && from < knownInterval.firstKey()) {
                lastLocation = traverseUpTo(from, knownInterval.firstKey(), locations::add);
                if (lastLocation != knownInterval.firstKey()) {
                    lastLocation = skipInstruction(lastLocation);
                }
            }
        }

        // keep locations sorted!
        boolean skipNext = false;
        List<Integer> invalidLocations = new ArrayList<>();
        for (Map.Entry<Integer, Integer> currentLocation : knownInterval.entrySet()) {
            int currentDecodedLocation = currentLocation.getKey();
            if (skipNext) {
                skipNext = false;
                if (lastLocation > currentDecodedLocation) {
                    invalidLocations.add(currentDecodedLocation);
                    continue;
                }
            }

            if (lastLocation != -1 && lastLocation < currentDecodedLocation) {
                lastLocation = traverseUpTo(lastLocation, currentDecodedLocation, locations::add);

                if (lastLocation < currentDecodedLocation) {
                    invalidLocations.add(currentDecodedLocation);
                    // move ahead because we will try to traverse to the end from the lastLocation
                    // after the loop
                    lastLocation = skipInstruction(lastLocation);
                    break;
                } else if (lastLocation == to) {
                    // we fit
                    locations.add(currentDecodedLocation);
                }
            } else {
                if (lastLocation > currentDecodedLocation) {
                    skipNext = true;
                } else {
                    locations.add(currentDecodedLocation);
                    lastLocation = currentLocation.getValue();
                }
            }
        }
        for (int invalidLocation : invalidLocations) {
            flowGraph.remove(invalidLocation);
            forgetWaypoints(invalidLocation);
        }

        if (lastLocation == -1) {
            lastLocation = from;
        }

        if (lastLocation < to) {
            int newTo = traverseUpTo(lastLocation, to, locations::add);
            if (newTo == to) {
                locations.add(newTo);
            }
        }

        return locations;
    }

    synchronized void flushCache(int fromLocationInclusive, int toLocationExclusive) {
        flowGraph.subMap(fromLocationInclusive, toLocationExclusive).clear();
        forgetWaypoints(fromLocationInclusive);
    }

    /**
     * Forgets instructions which were only guessed from the known ones, because the memory could change unnoticed.
     */
    synchronized void forgetWaypoints() {
        waypoints.clear();
    }

    private void forgetWaypoints(int fromLocationInclusive) {
        waypoints.tailSet(fromLocationInclusive, true).clear();
    }

    synchronized int getLongestInstructionSize() {
        return longestInstructionSize;
    }
}
