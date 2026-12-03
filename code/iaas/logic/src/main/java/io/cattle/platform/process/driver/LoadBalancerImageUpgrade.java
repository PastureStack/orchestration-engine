package io.cattle.platform.process.driver;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ordering for platform-managed image releases, not arbitrary user images. */
public final class LoadBalancerImageUpgrade {
    private static final String MANAGED = "ghcr.io/pasturestack/load-balancer-service";
    private static final String LEGACY = "docker.io/rancher/lb-service-haproxy";
    private static final Pattern RELEASE = Pattern.compile("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)");
    private static final Pattern DIGEST = Pattern.compile("sha256:[a-f0-9]{64}");

    private LoadBalancerImageUpgrade() {
    }

    private record Image(String repository, String version, boolean pinned) {
    }

    private static Image parse(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        text = text.trim().replaceFirst("^docker:(?://)?", "");
        String[] parts = text.split("@", -1);
        if (parts.length > 2 || parts.length == 2 && !DIGEST.matcher(parts[1]).matches()) {
            return null;
        }
        int colon = parts[0].lastIndexOf(':');
        if (colon <= parts[0].lastIndexOf('/')) {
            return null;
        }
        String repository = parts[0].substring(0, colon);
        String version = parts[0].substring(colon + 1);
        if (repository.equals("rancher/lb-service-haproxy")) {
            repository = LEGACY;
        } else if (repository.equals("index.docker.io/rancher/lb-service-haproxy")) {
            repository = LEGACY;
        }
        if ((!MANAGED.equals(repository) && !LEGACY.equals(repository)) || !RELEASE.matcher(version).matches()) {
            return null;
        }
        return new Image(repository, version, parts.length == 2);
    }

    private static int compare(Image left, Image right) {
        Matcher a = RELEASE.matcher(left.version());
        Matcher b = RELEASE.matcher(right.version());
        a.matches();
        b.matches();
        for (int part = 1; part <= 3; part++) {
            int result = new BigInteger(a.group(part)).compareTo(new BigInteger(b.group(part)));
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    /** Automatic defaults must never replace pins, custom images or newer releases. */
    public static boolean automaticTargetIsNewer(Object current, Object target) {
        Image from = parse(current);
        Image to = parse(target);
        return from != null && to != null && !from.pinned() && MANAGED.equals(to.repository())
                && compare(from, to) < 0;
    }

    public static boolean isLegacy(Object current) {
        Image image = parse(current);
        return image != null && LEGACY.equals(image.repository());
    }

    /** Rollback has its own action; a normal managed image upgrade cannot go backwards. */
    public static boolean isDowngrade(Object current, Object target) {
        Image from = parse(current);
        Image to = parse(target);
        if (from == null || to == null) {
            return false;
        }
        if (MANAGED.equals(from.repository()) && LEGACY.equals(to.repository())) {
            return true;
        }
        return from.repository().equals(to.repository()) && compare(from, to) > 0;
    }
}
