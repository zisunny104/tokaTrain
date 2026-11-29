package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.entity.Attribute;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityControllable;
import cn.nukkit.entity.EntityRideable;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.math.Vector3f;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.network.protocol.UpdateAttributesPacket;
import cn.nukkit.plugin.Plugin;

/** Somebody sitting on a bench of a car: an unseen entity that is there only while ridden. */
public final class CarSeat extends CarModel implements EntityRideable, EntityControllable {
    private final Plugin plugin;
    private final StandingCar car;
    /** Where somebody getting up is put. */
    Vector3 aisle;
    /** Set while the car drives: getting up is not possible then. */
    boolean locked;
    private final float height;
    /** Whether this is the chair of the driver. */
    boolean driver;
    /** The forward or back the rider is pressing, -1 to 1. */
    double lever;

    CarSeat(Plugin plugin, StandingCar car, FullChunk chunk, CompoundTag nbt, Vector3 aisle, float height) {
        super(chunk, nbt);
        this.plugin = plugin;
        this.car = car;
        this.aisle = aisle;
        this.height = height;
        setDataFlag(DATA_FLAGS, DATA_FLAG_INVISIBLE, true);
    }

    @Override
    public boolean mountEntity(Entity entity, byte mode) {
        boolean mounted = super.mountEntity(entity, mode);
        if (mounted && entity instanceof Player player) {
            // The client draws hearts for what it rides; a seat has none to show.
            var packet = new UpdateAttributesPacket();
            packet.entityId = getId();
            packet.entries = new Attribute[]{Attribute.getAttribute(Attribute.MAX_HEALTH).setMaxValue(0).setValue(0)};
            player.dataPacket(packet);
        }
        return mounted;
    }

    @Override
    public void onPlayerInput(Player player, double strafe, double forward) {
        lever = forward;
    }

    @Override
    public Vector3f getMountedOffset(Entity entity) {
        return new Vector3f(0, height);
    }

    @Override
    public float getWidth() {
        return 0.01f;
    }

    @Override
    public float getHeight() {
        return 0.01f;
    }

    @Override
    public boolean onUpdate(int currentTick) {
        if (!closed && !locked && passengers.isEmpty()) close();
        return !closed;
    }

    @Override
    public boolean dismountEntity(Entity entity, boolean sendLinks) {
        boolean left = super.dismountEntity(entity, sendLinks);
        if (!left || !plugin.isEnabled()) return left;
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
            // Not refusing in the first place keeps leaving the server and being sent elsewhere working; somebody who
            // is still right there only meant to get up. The driver gets up from the desk instead.
            if ((locked || driver) && !closed && entity instanceof Player player && player.isOnline() && player.isAlive()
                    && player.riding == null && player.level == level && player.distanceSquared(this) < 25) {
                mountEntity(player);
                car.keptSeated(this, player);
                return;
            }
            // Not when getting up was part of going somewhere else.
            if (entity instanceof Player player && player.isOnline() && player.riding == null && player.level == level
                    && player.distanceSquared(this) < 9) player.teleport(aisle);
            if (!closed) close();
        }, 1);
        return true;
    }
}
