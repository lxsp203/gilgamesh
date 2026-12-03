package dev.gilgamesh.entity;

import dev.gilgamesh.GilgameshMod;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, GilgameshMod.ID);

    public static final RegistryObject<EntityType<ThrownWeaponEntity>> THROWN_WEAPON =
            ENTITIES.register("thrown_weapon", () -> EntityType.Builder
                    .<ThrownWeaponEntity>of(ThrownWeaponEntity::new, MobCategory.MISC)
                    .sized(0.25F, 0.25F)
                    .clientTrackingRange(96)
                    .updateInterval(1)
                    .build("thrown_weapon"));

    private ModEntities() {
    }
}
