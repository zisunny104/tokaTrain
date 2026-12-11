package dev.toka.train;

import cn.nukkit.entity.Entity;
import cn.nukkit.entity.custom.CustomEntity;
import cn.nukkit.entity.custom.EntityDefinition;
import cn.nukkit.entity.custom.EntityManager;
import cn.nukkit.entity.data.IntEntityData;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.nbt.tag.CompoundTag;

/**
 * The look of a car: one custom entity drawn by the resource pack in the jar. It carries nobody and is never written to
 * the world; what can be walked on are the blocks set under it.
 * CarSeat is the same entity unseen.
 */
public class CarModel extends Entity implements CustomEntity {
    static final String IDENTIFIER = "toka:car";
    /** The geometries after the door states 0 (shut), 1 (left open), 2 (right open) and 3 (both): the two set ends. */
    static final int FRONT = 4, BACK = 5;
    /** Added to a door state: the car with the driver's place, its front toward the head of the set. */
    static final int HEAD = 6;
    static final int PANTOGRAPH = 10;
    /** The two set ends with their end door open. */
    static final int FRONT_OPEN = 11, BACK_OPEN = 12;
    /** The folds over the place two cars meet. */
    static final int JOINT = 13;
    private static EntityDefinition definition;

    public CarModel(FullChunk chunk, CompoundTag nbt) {
        super(chunk, nbt);
    }

    /**
     * Registers the entity, which the server only takes while plugins are being loaded. False when it is too late,
     * as after a reload that first brings the entity in; a restart then does it.
     */
    static boolean register() {
        definition = EntityManager.get().getDefinition(IDENTIFIER);
        if (definition != null) return true;
        try {
            var made = EntityDefinition.builder().identifier(IDENTIFIER).implementation(CarModel.class).build();
            EntityManager.get().registerDefinition(made);
            definition = made;
            return true;
        } catch (IllegalStateException | IllegalArgumentException error) {
            return false;
        }
    }

    static boolean registered() {
        return definition != null;
    }

    void shape(int variant) {
        setDataProperty(new IntEntityData(DATA_VARIANT, variant));
    }

    /** Raises the end the model calls its front, or lowers it below 0, by whole degrees. */
    void tip(double degrees) {
        // 0 is what an entity that was never told has, so level is sent as 90.
        setDataProperty(new IntEntityData(DATA_MARK_VARIANT, 90 + (int) Math.round(degrees)));
    }

    @Override
    public EntityDefinition getEntityDefinition() {
        return definition;
    }

    @Override
    public int getNetworkId() {
        return definition.getRuntimeId();
    }

    @Override
    public float getWidth() {
        // Next to nothing: the client draws a shadow as wide as this, in the middle of the saloon floor.
        return 0.01f;
    }

    @Override
    public float getHeight() {
        return 1;
    }

    @Override
    public boolean onUpdate(int currentTick) {
        return !closed;
    }

    @Override
    public boolean attack(EntityDamageEvent source) {
        return false;
    }

    @Override
    public boolean canSaveToStorage() {
        return false;
    }
}
