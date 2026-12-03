package io.cattle.platform.process.driver;

import static org.junit.Assert.*;
import org.junit.Test;

public class LoadBalancerImageUpgradeTest {
    private static final String IMAGE = "docker:ghcr.io/pasturestack/load-balancer-service:";

    @Test
    public void onlyStrictlyNewerManagedReleasesAreAutomaticCandidates() {
        assertTrue(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.35", IMAGE + "v0.9.37"));
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.37", IMAGE + "v0.9.35"));
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.37", IMAGE + "v0.9.37"));
        assertTrue(LoadBalancerImageUpgrade.isDowngrade(IMAGE + "v0.9.37", IMAGE + "v0.9.35"));
        assertFalse(LoadBalancerImageUpgrade.isDowngrade(IMAGE + "v0.9.37", IMAGE + "v0.9.37"));
    }

    @Test
    public void numericOrderingDoesNotConfusePrefixesOrOverflow() {
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.350", IMAGE + "v0.9.35"));
        assertTrue(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.9", IMAGE + "v0.9.10"));
        assertTrue(LoadBalancerImageUpgrade.isDowngrade(IMAGE + "v999999999999999999999.0.0", IMAGE + "v0.9.37"));
    }

    @Test
    public void explicitPinsCustomRepositoriesAndUnknownTagsArePreserved() {
        for (Object source : new Object[] {null, "", IMAGE + "v0.9.35@sha256:" + "a".repeat(64),
                IMAGE + "custom", IMAGE + "v0.9.35-hotfix", "registry.example/team/lb:v0.9.35",
                "sha256:" + "a".repeat(64), IMAGE + "v00.9.35"}) {
            assertFalse(String.valueOf(source), LoadBalancerImageUpgrade.automaticTargetIsNewer(source, IMAGE + "v0.9.37"));
        }
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.35", "registry.example/lb:v0.9.37"));
    }

    @Test
    public void originalLegacyMigrationIsRecognizedButReverseReplacementIsNot() {
        assertTrue(LoadBalancerImageUpgrade.isLegacy("docker:rancher/lb-service-haproxy:v0.9.6"));
        assertTrue(LoadBalancerImageUpgrade.automaticTargetIsNewer("docker:rancher/lb-service-haproxy:v0.9.6", IMAGE + "v0.9.37"));
        assertTrue(LoadBalancerImageUpgrade.isDowngrade(IMAGE + "v0.9.37", "docker:rancher/lb-service-haproxy:v0.9.6"));
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.37", "docker:rancher/lb-service-haproxy:v0.9.6"));
    }

    @Test
    public void targetDigestDoesNotHideItsVersionAndPinnedSourcesStillRejectDowngrades() {
        assertTrue(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.35", IMAGE + "v0.9.37@sha256:" + "b".repeat(64)));
        assertFalse(LoadBalancerImageUpgrade.automaticTargetIsNewer(IMAGE + "v0.9.37", IMAGE + "v0.9.35@sha256:" + "b".repeat(64)));
        assertTrue(LoadBalancerImageUpgrade.isDowngrade(IMAGE + "v0.9.37@sha256:" + "a".repeat(64), IMAGE + "v0.9.35"));
    }
}
