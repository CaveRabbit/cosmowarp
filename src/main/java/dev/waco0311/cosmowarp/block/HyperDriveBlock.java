package dev.waco0311.cosmowarp.block;

import dev.waco0311.cosmowarp.block.entity.HyperDriveBlockEntity;
import dev.waco0311.cosmowarp.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Hyper Drive (trial): sneak + right-click with an empty hand -- or a rising redstone edge --
 * opens a gate in front of the ship (the drive's FACING is "forward"), charges, then jumps the
 * whole physicalized structure into Hyperspace at 1/100 of the current X/Z, or -- when already in
 * Hyperspace -- back out to the origin dimension at 100x. Plain right-click opens the control
 * panel (HyperDriveScreen). Uses Config.HYPER_COST_FE per jump.
 */
public class HyperDriveBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final com.mojang.serialization.MapCodec<HyperDriveBlock> CODEC = simpleCodec(HyperDriveBlock::new);

    /** idle / charging / cooldown -- picks the model variant. */
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<HyperDrivePhase> PHASE =
            net.minecraft.world.level.block.state.properties.EnumProperty.create("phase", HyperDrivePhase.class);
    /** true while in Hyperspace (next jump is an exit): cyan model variant instead of violet. */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty EXIT =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("exit");

    /** Light level per phase (used by ModBlocks). */
    public static int lightFor(BlockState state) {
        return switch (state.getValue(PHASE)) {
            case CHARGING -> 13;
            case IDLE -> 7;
            case COOLDOWN -> 3;
        };
    }

    public HyperDriveBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(PHASE, HyperDrivePhase.IDLE).setValue(EXIT, false));
    }

    @Override
    protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PHASE, EXIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(EXIT, dev.waco0311.cosmowarp.world.ModDimensions.isHyperspace(context.getLevel().dimension()));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HyperDriveBlockEntity(ModBlockEntities.HYPER_DRIVE.get(), pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof HyperDriveBlockEntity drive)) return InteractionResult.PASS;

        if (player.isShiftKeyDown()) {
            HyperDriveBlockEntity.JumpResult result = drive.beginJump();
            if (result == HyperDriveBlockEntity.JumpResult.COOLDOWN
                    || result == HyperDriveBlockEntity.JumpResult.ALREADY_CHARGING) {
                player.displayClientMessage(drive.statusMessage(), true);
            } else {
                player.displayClientMessage(Component.translatable(
                        "message.cosmowarp.hyper." + result.name().toLowerCase()), true);
            }
        } else {
            // Plain right-click: open the control panel.
            player.openMenu(drive, buf -> buf.writeBlockPos(pos));
        }
        return InteractionResult.SUCCESS;
    }

    @Nullable
    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (lvl, pos, st, be) -> {
            if (be instanceof HyperDriveBlockEntity drive) drive.tick();
        };
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (level.isClientSide) return;
        if (level.getBlockEntity(pos) instanceof HyperDriveBlockEntity drive) {
            drive.onRedstone(level.hasNeighborSignal(pos));
        }
    }
}
