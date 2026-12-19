package dev.waco0311.cosmowarp.block;

import dev.waco0311.cosmowarp.block.entity.CreativeDriveBlockEntity;
import dev.waco0311.cosmowarp.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Creative-only debug/admin tool: an instant, no-cost, no-charge-up variant of Warp Drive that
 * jumps a physicalized structure to ANY typed XYZ + dimension rather than only a registered
 * point. Obtainable only via the creative inventory/give (no crafting recipe -- see ModItems) and
 * drops nothing when broken (Properties.noLootTable() below, so no loot_table json is needed).
 *
 * Same directional-console shape/pattern as WarpDriveBlock/CrystalDriverBlock; placeholder
 * shape/appearance until a real model exists.
 */
public class CreativeDriveBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final com.mojang.serialization.MapCodec<CreativeDriveBlock> CODEC = simpleCodec(CreativeDriveBlock::new);

    private static final VoxelShape SHAPE = net.minecraft.world.phys.shapes.Shapes.box(
            0.0, 0.0, 0.0625, 1.0, 1.0, 1.0);

    public CreativeDriveBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CreativeDriveBlockEntity(ModBlockEntities.CREATIVE_DRIVE.get(), pos, state);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player,
                                                                   BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof net.minecraft.world.MenuProvider provider) {
            player.openMenu(provider, buf -> buf.writeBlockPos(pos));
        }
        return net.minecraft.world.InteractionResult.SUCCESS;
    }
}
