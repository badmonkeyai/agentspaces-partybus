/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.partybus;

import ai.badmonkey.agentspaces.common.id.PeerId;
import ai.badmonkey.agentspaces.partybus.fleet.PartyBusFleet.Peer;
import ai.badmonkey.agentspaces.peering.membership.GroupMembership;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The fleet tests' waits: each polls every 250 ms, fails at its ceiling, and reports how long it took.
 *
 * <p>Inside the workspace the {@code measure} Maven profile adds {@code src/test-measure/java}, whose
 * {@code MeasuredRecorder} records each wait under its metric id through agentspaces-test-measure
 * (srad/feature-measurements.md). Built anywhere else that class is absent and the plain poll below runs
 * instead: same interval, same ceiling, nothing recorded.
 */
final class Waits {

    /** The ceiling policy's floor: a liveness ceiling is at least 30 s. */
    static final Duration FLOOR = Duration.ofSeconds(30);

    /** The poll interval of every wait. */
    static final Duration POLL = Duration.ofMillis(250);

    /** Waits for a condition and returns the milliseconds it took; throws AssertionError at the ceiling. */
    interface Recorder {
        double await(String metric, Object[] params, Duration ceiling, BooleanSupplier condition,
                     Supplier<String> diagnostics);
    }

    private static final Recorder RECORDER = recorder();

    private Waits() {
    }

    private static Recorder recorder() {
        try {
            return (Recorder) Class.forName("ai.badmonkey.agentspaces.partybus.MeasuredRecorder")
                    .getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException absent) {
            return Waits::poll;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("MeasuredRecorder is on the test classpath but cannot be built", e);
        }
    }

    /**
     * Waits for a condition.
     *
     * @param params key, value pairs naming this wait's parameters (none is fine)
     * @return the milliseconds it took
     */
    static double await(String metric, Object[] params, Duration ceiling, BooleanSupplier condition,
                        Supplier<String> diagnostics) {
        return RECORDER.await(metric, params, ceiling, condition, diagnostics);
    }

    /**
     * Waits for a probe to return a value.
     *
     * @return the value, present; past the ceiling the test fails with the metric named
     */
    static <T> Optional<T> await(String metric, Supplier<Optional<T>> probe, Duration ceiling) {
        // fm: (a) ceiling as given, at least 30 s (policy)
        Duration cap = ceiling.compareTo(FLOOR) < 0 ? FLOOR : ceiling;
        AtomicReference<T> got = new AtomicReference<>();
        await(metric, new Object[0], cap, () -> {
            Optional<T> o = probe.get();
            if (o != null && o.isPresent()) {
                got.set(o.get());
                return true;
            }
            return false;
        }, () -> "");
        return Optional.of(got.get());
    }

    /**
     * Waits until the turret's membership knows every other seat: the formation a fixed 2.5 s sleep used to
     * stand for. A write made before then still arrives by anti-entropy; this keeps the first stage of a
     * run from paying for it.
     */
    static void formed(Peer turret, java.util.List<Peer> seats) {
        Set<PeerId> others = seats.stream().map(Peer::peerId).filter(id -> !id.equals(turret.peerId()))
                .collect(Collectors.toSet());
        GroupMembership membership = turret.runtime().membership();
        double ms = await("partybus.fleet.formed", new Object[0], Duration.ofSeconds(60),
                () -> membership.allMembers().stream().map(GroupMembership.Member::id).collect(Collectors.toSet())
                        .containsAll(others),
                () -> "the turret knows " + membership.allMembers().size() + " of " + others.size()
                        + " other seats");
        System.out.println("PARTYBUS-MEASURE partybus.fleet.formed " + Math.round(ms) + " ms ("
                + others.size() + " seats)");
    }

    /** The parameters as sorted {@code key=value} text, the way the measurements store names them. */
    static String paramsText(Object[] params) {
        TreeMap<String, Object> sorted = new TreeMap<>();
        for (int i = 0; i + 1 < params.length; i += 2) {
            sorted.put(String.valueOf(params[i]), params[i + 1]);
        }
        return sorted.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(","));
    }

    /** The unmeasured wait: polls until the condition holds, failing at the ceiling with the metric named. */
    private static double poll(String metric, Object[] params, Duration ceiling, BooleanSupplier condition,
                               Supplier<String> diagnostics) {
        long start = System.nanoTime();
        long deadline = start + ceiling.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() - deadline >= 0) {
                String d = diagnostics.get();
                String p = paramsText(params);
                throw new AssertionError(metric + (p.isEmpty() ? "" : "{" + p + "}") + ": not met within "
                        + ceiling.toMillis() + " ms" + (d == null || d.isEmpty() ? "" : " (" + d + ")"));
            }
            try {
                Thread.sleep(POLL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(metric + ": interrupted while waiting", e);
            }
        }
        return (System.nanoTime() - start) / 1_000_000.0;
    }
}
