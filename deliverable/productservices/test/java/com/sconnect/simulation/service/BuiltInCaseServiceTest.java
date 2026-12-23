package com.sconnect.simulation.service;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.sconnect.simulation.model.SimulationContracts.BuiltInCaseDescriptor;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class BuiltInCaseServiceTest {

    private final BuiltInCaseService service = new BuiltInCaseService();

    @Test
    void ieeeDescriptorsMatchContractTopologyCounts() {
        Map<String, BuiltInCaseDescriptor> byCode = service.listDescriptors().stream()
                .collect(Collectors.toMap(BuiltInCaseDescriptor::caseCode, Function.identity()));

        assertThat(byCode).hasSize(3);
        assertTopology(byCode.get("IEEE_14"), "IEEE_14", 14, 20, 5);
        assertTopology(byCode.get("IEEE_30"), "IEEE_30", 30, 41, 6);
        assertTopology(byCode.get("IEEE_118"), "IEEE_118", 118, 186, 54);
    }

    private static void assertTopology(BuiltInCaseDescriptor descriptor,
                                       String caseCode,
                                       int busCount,
                                       int branchCount,
                                       int generatorCount) {
        assertThat(descriptor).isNotNull();
        assertThat(descriptor.caseCode()).isEqualTo(caseCode);
        assertThat(descriptor.format()).isEqualTo("XIIDM");
        assertThat(descriptor.busCount()).isEqualTo(busCount);
        assertThat(descriptor.branchCount()).isEqualTo(branchCount);
        assertThat(descriptor.generatorCount()).isEqualTo(generatorCount);
        assertThat(descriptor.sha256()).matches("^[0-9a-f]{64}$");
        assertThat(descriptor.sizeBytes()).isPositive().isLessThanOrEqualTo(20L * 1024 * 1024);
    }

    @Test
    void xiidmExportIsStableAndLoadable() {
        BuiltInCaseService secondInstance = new BuiltInCaseService();
        for (BuiltInCaseDescriptor descriptor : service.listDescriptors()) {
            BuiltInCaseDescriptor other = secondInstance.findDescriptor(descriptor.caseCode()).orElseThrow();
            assertThat(other.sha256()).isEqualTo(descriptor.sha256());
            assertThat(other.sizeBytes()).isEqualTo(descriptor.sizeBytes());

            BuiltInCaseService.BuiltInCase builtInCase = service.findCase(descriptor.caseCode()).orElseThrow();
            byte[] bytes = builtInCase.xiidmBytes();
            assertThat(bytes).hasSize((int) descriptor.sizeBytes());
            assertThat(SharedStorageService.sha256Hex(bytes)).isEqualTo(descriptor.sha256());

            Network network = NetworkSerDe.read(new ByteArrayInputStream(bytes));
            assertThat(network.getBusView().getBusStream().count()).isEqualTo(descriptor.busCount());
            assertThat(network.getBranchCount()).isEqualTo(descriptor.branchCount());
            assertThat(network.getGeneratorCount()).isEqualTo(descriptor.generatorCount());
        }
    }

    @Test
    void unknownCaseCodeIsEmpty() {
        assertThat(service.findCase("IEEE_9")).isEmpty();
        assertThat(service.findDescriptor("IEEE_9")).isEmpty();
    }
}
