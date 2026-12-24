package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityRideable;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.math.Vector3f;
import cn.nukkit.nbt.tag.CompoundTag;

/** Somebody sitting on a bench of a car: an unseen entity that is there only while ridden. */
public final class CarSeat extends CarModel implements EntityRideable {
    private final Main plugin;
    final StandingCar car;
    /** Where somebody getting up is put. */
    Vector3 aisle;
    /** Between somebody pressing to get up and the answer to it, a tick later. */
    private boolean leaving;
    /** The tick somebody held to the seat was last answered, so that a held key does not repeat it. */
    int answered = -1000;
    /** How many times in a row the rider has pressed to get up on the way. */
    int presses;
    private final float height;
    /** Whether this is the chair of the driver. */
    boolean driver;
    /** Counts the changes of the held slot, so that a wait begun before the last one does nothing. */
    int picked;
    /** The forward or back the rider is pressing, -1 to 1. */
    double lever;
    /** The step of the lever, -2 braking, 0 coasting, 2 power. */
    int notch;
    /** Held until the lever is put back to coasting. */
    boolean emergency;

    CarSeat(Main plugin, StandingCar car, FullChunk chunk, CompoundTag nbt, Vector3 aisle, float height) {
        super(chunk, nbt);
        this.plugin = plugin;
        this.car = car;
        this.aisle = aisle;
        this.height = height;
        setDataFlag(DATA_FLAGS, DATA_FLAG_INVISIBLE, true);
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
        // Also the end of a seat whose rider left the server.
        if (!closed && !leaving && passengers.isEmpty()) close();
        return !closed;
    }

    @Override
    public boolean dismountEntity(Entity entity, boolean sendLinks) {
        boolean left = super.dismountEntity(entity, sendLinks);
        if (!left || !plugin.isEnabled()) return left;
        leaving = true;
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
            leaving = false;
            if (closed || !passengers.isEmpty()) return;
            // Only somebody still right here meant to get up; leaving the server or being sent elsewhere just ends it.
            if (entity instanceof Player player && player.isOnline() && player.isAlive() && player.riding == null
                    && player.level == level && player.distanceSquared(this) < 25) {
                // Whether one may get up is asked of the car, so it cannot disagree with what the car is doing.
                if (car.held() && !car.insists(this, player)) {
                    mountEntity(player);
                    return;
                }
                if (driver) {
                    driver = false;
                    plugin.hotbar().restore(player);
                }
                // The way out is known while the car stands as blocks, or halted on the line.
                if (car.resting() || car.halted()) player.teleport(aisle);
            }
            car.gotUp(this);
            close();
        }, 1);
        return true;
    }

    /** Closing does not get anybody up by itself; a rider left on a seat that is gone could not sit again. */
    @Override
    public void close() {
        for (Entity passenger : java.util.List.copyOf(passengers)) {
            super.dismountEntity(passenger, true);
            if (passenger instanceof Player player && plugin.hotbar() != null) plugin.hotbar().restore(player);
        }
        super.close();
    }
}
