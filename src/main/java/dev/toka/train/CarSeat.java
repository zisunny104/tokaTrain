package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityRideable;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.math.Vector3f;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.plugin.Plugin;

/** Somebody sitting on a bench of a car: an unseen entity that is there only while ridden. */
public final class CarSeat extends CarModel implements EntityRideable {
    private final Plugin plugin;
    /** Where somebody getting up is put. */
    private final Vector3 aisle;
    private final float height;
    /** Whether this is the chair of the driver. */
    boolean driver;

    CarSeat(Plugin plugin, FullChunk chunk, CompoundTag nbt, Vector3 aisle, float height) {
        super(chunk, nbt);
        this.plugin = plugin;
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
        if (!closed && passengers.isEmpty()) close();
        return !closed;
    }

    @Override
    public boolean dismountEntity(Entity entity, boolean sendLinks) {
        boolean left = super.dismountEntity(entity, sendLinks);
        if (!left || !plugin.isEnabled()) return left;
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
            // Not when getting up was part of going somewhere else.
            if (entity instanceof Player player && player.isOnline() && player.riding == null && player.level == level
                    && player.distanceSquared(this) < 9) player.teleport(aisle);
            if (!closed) close();
        }, 1);
        return true;
    }
}
