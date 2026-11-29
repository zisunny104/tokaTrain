package dev.toka.train;

import cn.nukkit.entity.Entity;
import cn.nukkit.entity.custom.CustomEntity;
import cn.nukkit.entity.custom.EntityDefinition;
import cn.nukkit.entity.custom.EntityManager;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.level.format.FullChunk;
import cn.nukkit.nbt.tag.CompoundTag;

/**
 * The car as one custom entity drawn by the resource pack in the jar. A sample to look at: it does not move, carries
 * nobody and is never written to the world.
 */
public class CarModel extends Entity implements CustomEntity {
    static final String IDENTIFIER = "toka:car";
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
        return 1;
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
