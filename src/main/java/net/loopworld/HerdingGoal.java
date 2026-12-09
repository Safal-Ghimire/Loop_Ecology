package net.loopworld;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * Loose herding for animals that actually herd (cows, sheep, goats, horses, Naturalist deer/zebra/...).
 * An adult that has drifted away from its herd-mates walks back toward their centroid; once close,
 * it stops and grazes. Injected only into the configured herding types (LoopConfig.herdingEntityIds).
 *
 * Deliberately polite to existing AI:
 *  - uses only the MOVE flag, so panic/breed/tempt/follow-parent goals (higher priority) always win;
 *  - never runs while the mob has an attack target;
 *  - babies skip it (vanilla FollowParentGoal handles them).
 *
 * Not compiled against Minecraft in the sandbox. Lines marked VERIFY may need renaming in 26.3.
 */
public final class HerdingGoal extends Goal {
    private final Mob mob;
    private final double radius;     // herd-mate search radius (blocks)
    private final double joinDist;   // within this distance of the centroid, the animal is "in the herd"
    private final double speed;      // walk speed modifier
    private int cooldown;
    private Vec3 herdCenter;

    public HerdingGoal(Mob mob, double radius, double joinDist, double speed) {
        this.mob = mob;
        this.radius = radius;
        this.joinDist = joinDist;
        this.speed = speed;
        setFlags(EnumSet.of(Goal.Flag.MOVE));    // VERIFY in 26.3 (was setFlags / Goal.Flag.MOVE)
    }

    @Override
    public boolean canUse() {
        if (mob.getTarget() != null) return false;                 // fighting/hunting beats herding  // VERIFY getTarget
        if (mob.isBaby()) return false;                            // babies follow parents instead    // VERIFY isBaby
        if (--cooldown > 0) return false;
        cooldown = 40 + mob.getRandom().nextInt(40);               // stagger checks ~2-4s             // VERIFY getRandom
        herdCenter = findHerdCenter();
        return herdCenter != null;
    }

    @Override
    public boolean canContinueToUse() {
        return mob.getTarget() == null && herdCenter != null
                && mob.distanceToSqr(herdCenter) > joinDist * joinDist;   // VERIFY distanceToSqr(Vec3)
    }

    @Override
    public void start() { moveTowardHerd(); }

    @Override
    public void tick() {
        if (mob.getNavigation().isDone()) moveTowardHerd();        // VERIFY getNavigation / isDone
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();                                // VERIFY getNavigation / stop
        herdCenter = null;
    }

    private void moveTowardHerd() {
        // VERIFY in 26.3: navigation (was getNavigation().moveTo(x, y, z, speed))
        mob.getNavigation().moveTo(herdCenter.x, herdCenter.y, herdCenter.z, speed);
    }

    /** Centroid of same-type herd-mates, or null if there is no herd to rejoin (or we are already in it). */
    private Vec3 findHerdCenter() {
        AABB box = mob.getBoundingBox().inflate(radius);           // VERIFY in 26.3 (was inflate)
        // VERIFY in 26.3: level()/getEntitiesOfClass (was mob.level().getEntitiesOfClass(...))
        List<Mob> near = mob.level().getEntitiesOfClass(Mob.class, box,
                e -> e != mob && e.isAlive() && e.getType() == mob.getType());
        if (near.size() < 2) return null;                          // lone animal: nothing to join, vanilla wander rules
        double x = 0, y = 0, z = 0;
        for (Mob m : near) { x += m.getX(); y += m.getY(); z += m.getZ(); }   // VERIFY getX/getY/getZ
        Vec3 center = new Vec3(x / near.size(), y / near.size(), z / near.size());
        return mob.distanceToSqr(center) > joinDist * joinDist ? center : null;
    }
}
