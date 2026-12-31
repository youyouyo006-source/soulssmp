package dev.souls.smp.service;

import org.bukkit.util.Vector;

/**
 * Small vector helpers used by the weapon abilities. Kept separate from the
 * Bukkit calls so they can be unit tested without a running server.
 */
public final class AbilityMath {
    private AbilityMath() {
    }

    /**
     * Damage scales from 100% at the centre of an area to 50% at its edge.
     */
    public static double falloff(double distance, double radius) {
        if (radius <= 0.0 || distance <= 0.0) {
            return 1.0;
        }
        double ratio = Math.min(1.0, distance / radius);
        return 1.0 - 0.5 * ratio;
    }

    /**
     * Returns true when the direction to a target is inside a cone around the
     * look vector. Both vectors do not need to be normalised.
     */
    public static boolean inCone(Vector look, Vector toTarget, double minimumDot) {
        if (look == null || toTarget == null || look.lengthSquared() < 1.0e-9 || toTarget.lengthSquared() < 1.0e-9) {
            return false;
        }
        return look.clone().normalize().dot(toTarget.clone().normalize()) >= minimumDot;
    }

    public static Vector rotateY(Vector direction, double angleRadians) {
        double cos = Math.cos(angleRadians);
        double sin = Math.sin(angleRadians);
        double x = direction.getX();
        double z = direction.getZ();
        return new Vector(x * cos - z * sin, direction.getY(), x * sin + z * cos);
    }

    /**
     * Symmetric fan angle for the shot at {@code index} out of {@code count}.
     * A single shot or the middle shot of an odd volley has no rotation.
     */
    public static double spreadAngle(int index, int count, double stepRadians) {
        if (count <= 1) {
            return 0.0;
        }
        return (index - (count - 1) / 2.0) * stepRadians;
    }
}
