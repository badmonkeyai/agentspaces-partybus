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

import ai.badmonkey.agentspaces.measure.Measure;
import ai.badmonkey.agentspaces.measure.Params;
import ai.badmonkey.agentspaces.measure.Wait;

import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The measured waits (srad/feature-measurements.md): compiled only under the {@code measure} Maven profile,
 * which also puts agentspaces-test-measure on the test classpath. {@link Waits} finds this class by name.
 */
public final class MeasuredRecorder implements Waits.Recorder {

    @Override
    public double await(String metric, Object[] params, Duration ceiling, BooleanSupplier condition,
                        Supplier<String> diagnostics) {
        Params p = params.length == 0 ? Params.none() : Params.of(params);
        return Measure.await(metric, ceiling, condition,
                Wait.with().params(p).poll(Waits.POLL).diagnostics(diagnostics)).value();
    }
}
