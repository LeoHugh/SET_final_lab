package com.sconnect.simulation.health;

import com.powsybl.math.matrix.LUDecomposition;
import com.powsybl.math.matrix.SparseMatrix;
import com.powsybl.math.matrix.SparseMatrixFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Verifies PowSyBl KLU native library loading at startup/health-check time (contract §7.4).
 * Exposed as {@code klu} inside {@code GET /actuator/health}.
 */
@Component("kluHealthIndicator")
public class KluHealthIndicator implements HealthIndicator {

    @Override
    public Health health() {
        try {
            // Triggers AbstractMathNative static initializer (NativeLoader + nativeInit for KLU).
            Class.forName("com.powsybl.math.AbstractMathNative");
            SparseMatrix matrix = new SparseMatrixFactory().create(2, 2, 4);
            // PowSyBl SparseMatrix (CSC) requires entries in ascending column order.
            matrix.set(0, 0, 2.0);
            matrix.set(1, 0, -1.0);
            matrix.set(0, 1, -1.0);
            matrix.set(1, 1, 2.0);
            try (LUDecomposition decomposition = matrix.decomposeLU()) {
                decomposition.update(false);
                double[] rhs = {1.0, 0.0};
                decomposition.solve(rhs);
                if (Math.abs(rhs[0] - 2.0 / 3.0) > 1e-8 || Math.abs(rhs[1] - 1.0 / 3.0) > 1e-8) {
                    return Health.down()
                            .withDetail("klu", "DOWN")
                            .withDetail("reason", "unexpected linear solve result")
                            .build();
                }
            }
            return Health.up()
                    .withDetail("klu", "UP")
                    .withDetail("nativeLibrary", "loaded")
                    .build();
        } catch (Throwable e) {
            return Health.down()
                    .withDetail("klu", "DOWN")
                    .withDetail("error", e.getClass().getSimpleName())
                    .build();
        }
    }
}
