package dev.waco0311.cosmowarp.registry;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import dev.waco0311.cosmowarp.item.CreativeMemoryCardItem;
import dev.waco0311.cosmowarp.item.WarpCrystalItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import dev.waco0311.cosmowarp.item.MemoryCardItem;

public class ModItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Cosmonauticswarpdrive.MODID);

    // Raw ore drop, sanded down with Create's sand paper into MOON_CRYSTAL.
    public static final DeferredItem<Item> RAW_MOON_CRYSTAL = ITEMS.registerSimpleItem("raw_moon_crystal",
            new Item.Properties());

    // Finished sanded crystal, used as the core in the Warp Crystal recipe.
    public static final DeferredItem<Item> MOON_CRYSTAL = ITEMS.registerSimpleItem("moon_crystal",
            new Item.Properties());

    // Holds the recorded warp point list (see ModDataComponents.WARP_POINTS).
    // No default component is set here on purpose: reading ModDataComponents.WARP_POINTS.get()
    // during static init (before the data component registry event has fired) throws.
    // Consumers should read via stack.getOrDefault(ModDataComponents.WARP_POINTS.get(), List.of()).
    // Custom item class (not registerSimpleItem) so it can show a tooltip listing how many warp
    // points are saved -- otherwise identical crystals in an inventory look indistinguishable.
    public static final DeferredItem<WarpCrystalItem> WARP_CRYSTAL = ITEMS.register("warp_crystal",
            () -> new WarpCrystalItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<BlockItem> MOON_CRYSTAL_ORE = ITEMS.registerSimpleBlockItem(ModBlocks.MOON_CRYSTAL_ORE);
    public static final DeferredItem<BlockItem> WARP_DRIVE = ITEMS.registerSimpleBlockItem(ModBlocks.WARP_DRIVE);
    public static final DeferredItem<BlockItem> CRYSTAL_DRIVER = ITEMS.registerSimpleBlockItem(ModBlocks.CRYSTAL_DRIVER);

    // Test Drive: no texture/model yet (see ModBlocks.TEST_DRIVE), but still needs a BlockItem to
    // exist at all for /give or JEI to find it -- registering the block alone doesn't do this.
    public static final DeferredItem<BlockItem> TEST_DRIVE = ITEMS.registerSimpleBlockItem(ModBlocks.TEST_DRIVE);

    // Creative-only, no-cost, no-charge-up warp-to-anywhere block -- see CreativeDriveBlock.
    public static final DeferredItem<BlockItem> CREATIVE_DRIVE = ITEMS.registerSimpleBlockItem(ModBlocks.CREATIVE_DRIVE);

    public static final DeferredItem<BlockItem> HYPER_DRIVE = ITEMS.registerSimpleBlockItem(ModBlocks.HYPER_DRIVE);

    public static void register(net.neoforged.bus.api.IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
    // Cheap, non-Moon-derived recording medium: can register/store points but cannot itself
    // trigger a warp. See MemoryCardItem + WarpDriveBlockEntity#beginWarp().
    public static final DeferredItem<MemoryCardItem> MEMORY_CARD = ITEMS.register("memory_card",
            () -> new MemoryCardItem(new Item.Properties().stacksTo(1)));

    // Creative-only bookmark list for Creative Drive -- no recipe, no capacity cap. See
    // CreativeMemoryCardItem + CreativeDriveBlockEntity.
    public static final DeferredItem<CreativeMemoryCardItem> CREATIVE_MEMORY_CARD = ITEMS.register("creative_memory_card",
            () -> new CreativeMemoryCardItem(new Item.Properties().stacksTo(1)));
}
