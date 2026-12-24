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
    /** A door state on the standard body, or the long one, with a desk at both ends: a car on its own. */
    static final int TWIN = 28, LONG_TWIN = 32;
    static final int PANTOGRAPH = 10;
    /** The two set ends with their end door open. */
    static final int FRONT_OPEN = 11, BACK_OPEN = 12;
    /** The folds over the place two cars meet. */
    static final int JOINT = 13;
    private static EntityDefinition definition;
    private static final java.util.Map<String, EntityDefinition> types = new java.util.HashMap<>();
    private EntityDefinition appearance;

    static boolean register(String id) {
        if (IDENTIFIER.equals(id)) return registered();
        if (types.containsKey(id)) return true;
        if (EntityManager.get().getDefinition(id) != null) return false;
        try {
            var type = EntityDefinition.builder().identifier(id).implementation(CarModel.class).build();
            EntityManager.get().registerDefinition(type);
            types.put(id, type);
            return true;
        } catch (IllegalStateException | IllegalArgumentException e) { return false; }
    }

    static boolean available(String id) { return IDENTIFIER.equals(id) ? registered() : types.containsKey(id); }
    void appearance(String id) { appearance = types.get(id); }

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

    /** Local Bedrock X rotation in whole degrees. */
    void tip(int degrees) {
        // 0 is what an entity that was never told has, so level is sent as 90.
        setDataProperty(new IntEntityData(DATA_MARK_VARIANT, 90 + degrees));
    }

    @Override
    public EntityDefinition getEntityDefinition() {
        return appearance == null ? definition : appearance;
    }

    @Override
    public int getNetworkId() {
        return getEntityDefinition().getRuntimeId();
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
