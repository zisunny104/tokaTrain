package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.item.EntityMinecartEmpty;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;

/**
 * One car of a train. It has no physics of its own: the train places it every tick, so cars cannot drift apart, push
 * each other or be pushed. It is never written to the world, so a stopped server leaves no carts behind.
 */
public class TrainCart extends EntityMinecartEmpty {
    /** How far above the rail block the core keeps an ordinary cart; a train cart rides at the same height. */
    static final double ON_RAIL = 0.5;

    /** Who has paid on this train; the cars of one train share it. */
    java.util.Set<java.util.UUID> paid = new java.util.HashSet<>();

    /** Set when an administrator hits a car; the train then goes as a whole. */
    boolean broken;

    public TrainCart(FullChunk chunk, CompoundTag nbt) {
        super(chunk, nbt);
    }

    void place(double nx, double ny, double nz, double heading) {
        setPosition(new Vector3(nx, ny + ON_RAIL, nz));
        setRotation(heading, 0);
        updatePassengers();
        updateMovement();
    }

    @Override
    public boolean onUpdate(int currentTick) {
        return !closed;
    }

    @Override
    public boolean canSaveToStorage() {
        return false;
    }

    @Override
    public boolean attack(EntityDamageEvent source) {
        if (source instanceof cn.nukkit.event.entity.EntityDamageByEntityEvent hit && hit.getDamager() instanceof Player player
                && player.hasPermission("tokatrain.admin")) broken = true;
        return false;
    }

    @Override
    public void applyEntityCollision(Entity entity) {
    }

    @Override
    public void onPlayerInput(Player player, double strafe, double forward) {
    }

    @Override
    public void dropItem() {
    }
}
