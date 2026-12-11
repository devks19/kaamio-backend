package com.core.main.features.assignment.domain.policy;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderScoringPolicyTest {

    @Test
    void ranksCandidatesDeterministicallyWithUuidTieBreaker() {
        UUID highId = UUID.fromString("ffffffff-0000-0000-0000-000000000001");
        UUID lowId = UUID.fromString("00000001-0000-0000-0000-000000000001");
        UUID bestProximity = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");

        List<ProviderScoringPolicy.RankedProvider> ranked = ProviderScoringPolicy.rankCandidates(List.of(
                new ProviderScoringPolicy.CandidateInput(highId, 5.0, 25.0, 1, 3, 4.5),
                new ProviderScoringPolicy.CandidateInput(bestProximity, 1.0, 25.0, 0, 3, 5.0),
                new ProviderScoringPolicy.CandidateInput(lowId, 5.0, 25.0, 1, 3, 4.5)
        ));

        assertThat(ranked).hasSize(3);
        assertThat(ranked.get(0).providerId()).isEqualTo(bestProximity);
        // Tied scores resolve deterministically by UUID ascending
        assertThat(ranked.get(1).providerId()).isEqualTo(lowId);
        assertThat(ranked.get(2).providerId()).isEqualTo(highId);
    }
}
