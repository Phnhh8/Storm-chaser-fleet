package storm_chaser_fleet_lyxwb3fs.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import storm_chaser_fleet_lyxwb3fs.item.StormChaserDeployItem;

import java.util.List;

public class TornadoEntity extends Entity {
    private static final TrackedData<Integer> TORNADO_LEVEL =
            DataTracker.registerData(TornadoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> AGE_TICKS =
            DataTracker.registerData(TornadoEntity.class, TrackedDataHandlerRegistry.INTEGER);

    private Vec3d driftVelocity = new Vec3d(0.08, 0.0, 0.04);
    private int maxLifetimeTicks = 20 * 90; // 90 giây mặc định

    public TornadoEntity(EntityType<?> type, World world) {
        super(type, world);
        this.noClip = false;
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(TORNADO_LEVEL, 1);
        builder.add(AGE_TICKS, 0);
    }

    public void setTornadoLevel(int level) {
        int clamped = MathHelper.clamp(level, 1, 5);
        this.dataTracker.set(TORNADO_LEVEL, clamped);
        this.maxLifetimeTicks = 20 * (60 + clamped * 15);
    }

    public int getTornadoLevel() {
        return MathHelper.clamp(this.dataTracker.get(TORNADO_LEVEL), 1, 5);
    }

    public int getVortexAgeTicks() {
        return this.dataTracker.get(AGE_TICKS);
    }

    public double getPullRadius() {
        return switch (getTornadoLevel()) {
            case 1 -> 12.0;
            case 2 -> 18.0;
            case 3 -> 25.0;
            case 4 -> 34.0;
            default -> 45.0; // F5
        };
    }

    public double getVortexHeight() {
        return switch (getTornadoLevel()) {
            case 1 -> 18.0;
            case 2 -> 26.0;
            case 3 -> 36.0;
            case 4 -> 48.0;
            default -> 64.0; // F5
        };
    }

    public double getSuctionStrength() {
        return switch (getTornadoLevel()) {
            case 1 -> 0.055;
            case 2 -> 0.085;
            case 3 -> 0.125;
            case 4 -> 0.175;
            default -> 0.24; // F5
        };
    }

    public float getDamagePerTick() {
        return switch (getTornadoLevel()) {
            case 1 -> 0.5f;
            case 2 -> 1.0f;
            case 3 -> 1.8f;
            case 4 -> 2.8f;
            default -> 4.2f; // F5
        };
    }

    @Override
    public void tick() {
        super.tick();

        if (this.getWorld().isClient) {
            spawnClientFunnelParticles();
            return;
        }

        int age = this.dataTracker.get(AGE_TICKS) + 1;
        this.dataTracker.set(AGE_TICKS, age);

        if (age >= this.maxLifetimeTicks) {
            this.discard();
            return;
        }

        ServerWorld world = (ServerWorld) this.getWorld();
        updateStormMovement(world, age);
        applyVortexForcesToEntities(world, age);

        if (age % 25 == 0) {
            world.playSound(
                    null,
                    this.getBlockPos(),
                    SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER,
                    SoundCategory.WEATHER,
                    0.7f + getTornadoLevel() * 0.2f,
                    0.65f + (6 - getTornadoLevel()) * 0.08f
            );
        }
    }

    private void updateStormMovement(ServerWorld world, int age) {
        // Đổi hướng nhẹ theo sóng sin để đường đi lốc xoáy tự nhiên hơn
        double angleOffset = Math.sin(age * 0.03) * 0.025;
        double cos = Math.cos(angleOffset);
        double sin = Math.sin(angleOffset);

        double speedScale = 0.75 + getTornadoLevel() * 0.12;
        double nx = (this.driftVelocity.x * cos - this.driftVelocity.z * sin);
        double nz = (this.driftVelocity.x * sin + this.driftVelocity.z * cos);

        this.driftVelocity = new Vec3d(nx, 0.0, nz).normalize().multiply(0.09 * speedScale);

        // Giữ lốc bám bề mặt địa hình
        double groundY = findGroundY(world, this.getX(), this.getY(), this.getZ());
        double targetY = groundY;
        double dy = MathHelper.clamp(targetY - this.getY(), -0.5, 0.5);

        this.setVelocity(this.driftVelocity.x, dy, this.driftVelocity.z);
        this.move(net.minecraft.entity.MovementType.SELF, this.getVelocity());
    }

    private double findGroundY(ServerWorld world, double x, double y, double z) {
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);
        int startY = MathHelper.floor(y) + 4;
        for (int cy = startY; cy >= world.getBottomY(); cy--) {
            if (!world.getBlockState(new net.minecraft.util.math.BlockPos(bx, cy, bz)).isAir()) {
                return cy + 1.0;
            }
        }
        return y;
    }

    private void applyVortexForcesToEntities(ServerWorld world, int age) {
        double radius = getPullRadius();
        double height = getVortexHeight();
        double suction = getSuctionStrength();
        int level = getTornadoLevel();

        Box area = new Box(
                this.getX() - radius, this.getY() - 2.0, this.getZ() - radius,
                this.getX() + radius, this.getY() + height, this.getZ() + radius
        );

        List<Entity> targets = world.getOtherEntities(this, area, e -> e.isAlive() && !e.isSpectator());
        Vec3d center = new Vec3d(this.getX(), this.getY(), this.getZ());

        for (Entity target : targets) {
            double dx = center.x - target.getX();
            double dz = center.z - target.getZ();
            double horizDist = Math.sqrt(dx * dx + dz * dz);

            if (horizDist > radius || horizDist < 0.001) {
                continue;
            }

            // Vật phẩm deploy chưa được triển khai trong 10 giây (200 ticks): bị hút thẳng & cuốn bay
            if (target instanceof ItemEntity itemEntity && itemEntity.getStack().getItem() instanceof StormChaserDeployItem) {
                int unDeployedTicks = StormChaserDeployItem.getUnDeployedTicks(itemEntity.getStack());
                if (unDeployedTicks >= StormChaserDeployItem.DEPLOY_TIMEOUT_TICKS) {
                    pullAndConsumeUnDeployedItem(world, itemEntity, center, dx, dz, horizDist, suction);
                    continue;
                }
            }

            // Lực hướng tâm + lực tiếp tuyến tạo chuyển động xoáy tròn quanh tâm lốc
            double falloff = 1.0 - (horizDist / radius);
            double radialPull = suction * (0.4 + falloff * 1.4);
            double swirlForce = suction * (0.8 + falloff * 1.6);

            double dirX = dx / horizDist;
            double dirZ = dz / horizDist;
            // Vector vuông góc mặt phẳng XZ để tạo vòng xoáy
            double tangentX = -dirZ;
            double tangentZ = dirX;

            double vx = dirX * radialPull + tangentX * swirlForce;
            double vz = dirZ * radialPull + tangentZ * swirlForce;

            // Khi sát tâm lốc thì đẩy lên cao theo phễu
            double liftY = horizDist < (radius * 0.35)
                    ? (0.08 + level * 0.035) * (1.0 - horizDist / (radius * 0.35))
                    : 0.015 * falloff;

            Vec3d currentVel = target.getVelocity();
            target.setVelocity(
                    MathHelper.clamp(currentVel.x * 0.82 + vx, -1.8, 1.8),
                    MathHelper.clamp(currentVel.y * 0.85 + liftY, -1.2, 1.6),
                    MathHelper.clamp(currentVel.z * 0.82 + vz, -1.8, 1.8)
            );
            target.velocityModified = true;

            // Gây sát thương khi bị cuốn sát tâm từ F2 trở lên
            if (level >= 2 && horizDist < radius * 0.45 && age % 10 == 0 && target instanceof LivingEntity living) {
                living.damage(world.getDamageSources().flyIntoWall(), getDamagePerTick());
            }
        }
    }

    private void pullAndConsumeUnDeployedItem(ServerWorld world,
                                              ItemEntity itemEntity,
                                              Vec3d center,
                                              double dx,
                                              double dz,
                                              double horizDist,
                                              double suction) {
        double dirX = dx / horizDist;
        double dirZ = dz / horizDist;
        double tangentX = -dirZ;
        double tangentZ = dirX;

        // Kéo mạnh vào tâm và nâng lên cao
        itemEntity.setVelocity(
                dirX * suction * 3.2 + tangentX * suction * 3.5,
                0.28 + getTornadoLevel() * 0.06,
                dirZ * suction * 3.2 + tangentZ * suction * 3.5
        );
        itemEntity.velocityModified = true;

        // Khi chạm gần lõi lốc hoặc bay đủ cao thì bị lốc cuốn mất hẳn
        if (horizDist < 2.2 || (itemEntity.getY() - this.getY()) > (getVortexHeight() * 0.65)) {
            world.spawnParticles(
                    ParticleTypes.CLOUD,
                    itemEntity.getX(), itemEntity.getY(), itemEntity.getZ(),
                    14, 0.4, 0.6, 0.4, 0.08
            );
            world.playSound(
                    null,
                    itemEntity.getBlockPos(),
                    SoundEvents.ENTITY_ITEM_BREAK,
                    SoundCategory.WEATHER,
                    1.0f,
                    0.8f
            );
            itemEntity.discard();
        }
    }

    private void spawnClientFunnelParticles() {
        World world = this.getWorld();
        int level = getTornadoLevel();
        double height = getVortexHeight();
        int count = 4 + level * 3;

        for (int i = 0; i < count; i++) {
            double t = world.random.nextDouble();
            double y = this.getY() + t * height;
            double funnelRadius = (1.5 + level * 0.8) + t * (4.0 + level * 2.2);
            double angle = t * 14.0 + this.age * (0.25 + level * 0.06) + i;

            double px = this.getX() + Math.cos(angle) * funnelRadius;
            double pz = this.getZ() + Math.sin(angle) * funnelRadius;

            world.addParticle(
                    level >= 4 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.CLOUD,
                    px, y, pz,
                    -Math.sin(angle) * 0.05,
                    0.06 + level * 0.015,
                    Math.cos(angle) * 0.05
            );
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        setTornadoLevel(nbt.getInt("TornadoLevel"));
        this.dataTracker.set(AGE_TICKS, nbt.getInt("AgeTicks"));
        if (nbt.contains("DriftX") && nbt.contains("DriftZ")) {
            this.driftVelocity = new Vec3d(nbt.getDouble("DriftX"), 0.0, nbt.getDouble("DriftZ"));
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        nbt.putInt("TornadoLevel", getTornadoLevel());
        nbt.putInt("AgeTicks", getVortexAgeTicks());
        nbt.putDouble("DriftX", this.driftVelocity.x);
        nbt.putDouble("DriftZ", this.driftVelocity.z);
    }

    public static ItemStack tagAsUnDeployed(ItemStack stack) {
        if (stack.getItem() instanceof StormChaserDeployItem) {
            StormChaserDeployItem.resetUnDeployedTimer(stack);
        }
        return stack;
    }
}
