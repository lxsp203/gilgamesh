package dev.gilgamesh.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.gilgamesh.client.gate.Gate;
import dev.gilgamesh.client.gate.GateRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

import java.util.List;

/**
 * 「从王之财宝取出武器」的第一人称动画：状态机 + 门 + 武器。
 *
 * <h2>坐标</h2>
 * 锚点只在「开界面 / 开演示」那一刻用相机基算**一次**，之后存成世界坐标（门不贴镜头）：
 * <pre>world = eye + forward*dist + right*x + up*y</pre>
 * 绘制时顶点写 {@code 世界 − 相机}，再乘这一帧的视图矩阵（见 {@link #captureView}）。
 *
 * <h2>门是竖着的</h2>
 * 门面法线指向玩家的眼睛，所以它是一圈**立在面前**的金色圆盘，
 * 而不是平铺在地上/像一张桌子。{@link #gateUp()} 就是这圈盘面的「上」方向，
 * 武器只沿这一个方向运动，因此永远贴着门面、从门心正中往上走。
 *
 * <h2>时间轴（秒）</h2>
 * <pre>
 * 取出（DRAG）
 * 0.00–0.15  门张开
 * 0.15–0.62  武器从门心下方（剑尖在门心）笔直升到门心上方 0.22 格（剑柄停在门心），
 *            同时由小放大；整段剑身带一层金光（见 {@link TakeOutGlow}）
 * 0.62–0.85  抓握（手臂合拢，武器停在手里）
 * 0.85–1.15  收手，武器跟着手回位
 * 1.15–1.35  武器缩掉，门关闭
 *
 * 放回（PUT_IN，武器架某格刚被填上武器时触发）
 * 0.00–0.42  从武器当时停的位置沿同一条线沉回门心，同时缩小消失，金光同步收掉
 * </pre>
 */
public final class TakeOutAnimation {
    // ---- 视图空间锚点
    /**
     * 手（= 看得见的拳头，**不是**持物锚点）。
     *
     * <p>持物锚点 (0.56,-0.52,0.72) 在画面 82% 宽 / 102% 高，已经掉出下边缘 ——
     * 拿它当手去做骨架，整条手臂会被压进右下角，看上去"几乎不存在"。
     * 这里取的是拳头真正露在画面里的位置：67% 宽 / 76% 高。
     */
    public static final double HAND_X = 0.45D;
    public static final double HAND_Y = -0.40D;
    public static final double HAND_DIST = 1.10D;
    /** 持物锚点（画玩家原本手里的东西时用得到）。 */
    public static final double ITEM_X = 0.56D;
    public static final double ITEM_Y = -0.52D;
    public static final double ITEM_DIST = 0.72D;
    /** 门在手的**上方**这么多（门要压在手臂上面，不能和手重合）。 */
    public static final double GATE_LIFT = 0.12D;
    public static final double GATE_BACK = 0.0D;
    /** 门半径（格）。模型里门是 16×12 的盘 → 半径约 0.45。 */
    public static final float GATE_RADIUS = 0.45F;
    /** 手：三个 0.125 的方块，沿这个方向（视图基：右/上/前）依次排开，第一块在门心。 */
    public static final double HAND_CUBE = 0.125D;
    /** 手链方向：向下 + 朝镜头（模型里 3→5 是斜向上的反方向）。 */
    public static final double HAND_STEP_Y = -0.088D;
    public static final double HAND_STEP_DIST = -0.088D;
    /** 武器：竖条长 0.5625 格。 */
    public static final double WEAPON_LEN = 0.5625D;
    /**
     * 武器起点：门心**下方** 0.28 格 —— 剑尖正好落在门心上，像刚从门里探头。
     *
     * <p>0.28 ≈ 剑长的一半：起点剑尖在门心、终点剑柄在门心，整段就是"把剑从门心抽出来"。
     */
    public static final double WEAPON_LIFT_FROM = -0.28D;
    /** 武器终点：门心**上方** 0.22 格（剑柄停在门心，整把剑都露出门）。 */
    public static final double WEAPON_LIFT_TO = 0.22D;
    /** 起始缩放：刚从门心冒头时只有这么大。 */
    public static final float WEAPON_SCALE_FROM = 0.16F;
    /** 正常缩放。 */
    public static final float WEAPON_SCALE = 0.55F;

    // ---- 时间轴
    private static final double T_OPEN = 0.15D;
    private static final double T_DESCEND = 0.62D;
    private static final double T_GRAB = 0.85D;
    private static final double T_RETURN = 1.15D;
    private static final double TOTAL = 1.35D;
    /**
     * 放回动画时长（秒）。
     *
     * <p>比取出短一档：塞回去是个"收"的动作，拖太久会黏手；
     * 0.42 秒既看得清下沉，又不会让玩家等。
     */
    private static final double PUT_IN_SECONDS = 0.42D;
    private static final long DELAY_MS = 120L;

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("gilgamesh");

    private static ItemStack stack = ItemStack.EMPTY;
    private static int totalCount;
    private static long armedAt = -1L;
    private static long startMs = -1L;
    private static Gate gate;
    /**
     * 这一帧的视图矩阵（相机相对 → 相机空间）。
     *
     * <p>在 {@code AFTER_SOLID_BLOCKS} 抓：那个阶段 PoseStack 里装的正是视图矩阵。
     * 取物动画的所有几何都先算成**世界坐标**，绘制时才用 {@code 世界 − 相机} 再乘这个矩阵。
     */
    private static final org.joml.Matrix4f VIEW = new org.joml.Matrix4f();
    /** 同一帧的投影矩阵，用来把世界点投影成屏幕坐标做自检。 */
    private static final org.joml.Matrix4f PROJ = new org.joml.Matrix4f();

    /** 自检截图：每局只抓第一次播放。 */
    private static boolean shotTaken;
    private static boolean shotFailed;

    /** 每帧第一件事：把视图矩阵存下来（由 ClientEvents 在 AFTER_SOLID_BLOCKS 调用）。 */
    public static void captureView(RenderLevelStageEvent event) {
        VIEW.set(event.getPoseStack().last().pose());
        PROJ.set(event.getProjectionMatrix());
    }

    /** 世界点 → 屏幕比例（0..1，左上原点）；给自检日志用。 */
    public static String screen(Camera camera, Vec3 world) {
        Vec3 eye = camera.getPosition();
        org.joml.Vector4f v = new org.joml.Vector4f(
                (float) (world.x - eye.x), (float) (world.y - eye.y), (float) (world.z - eye.z), 1.0F);
        VIEW.transform(v);
        PROJ.transform(v);
        if (Math.abs(v.w) < 1.0E-5F) return "(behind)";
        return String.format("(%.0f%%, %.0f%%)",
                (v.x / v.w * 0.5F + 0.5F) * 100.0F, (0.5F - v.y / v.w * 0.5F) * 100.0F);
    }

    public static org.joml.Matrix4f viewMatrix() {
        return VIEW;
    }

    private TakeOutAnimation() {
    }

    // ------------------------------------------------------------ 状态机

    /** 五种状态：没有界面 / 界面打开 / 正拖着武器 / 正放回武器 / 手动演示。 */
    public enum State {
        /** 没有界面：原版手，什么也不画。 */
        IDLE,
        /** 宝库界面打开：手臂 + 门常驻。 */
        GUI,
        /** 正从面板里拖着一把武器：武器从门里笔直升出来。 */
        DRAG,
        /** 刚把武器塞回宝库格子：武器沿原路沉回门心（DRAG 的反过程）。 */
        PUT_IN,
        /** `/gg anim` 手动演示：等价于一次完整的 DRAG。 */
        DEMO
    }

    private static State state = State.IDLE;
    private static long stateSince;
    private static ItemStack dragged = ItemStack.EMPTY;

    /** 放回动画的起点（按下界面的那一刻，武器已经升到哪儿、多大）。 */
    private static double putInFromLift;
    private static float putInFromScale = WEAPON_SCALE;

    /**
     * 上一次看到的宝库武器架内容（54 格）。
     *
     * <p>「放回」没有一个稳定的客户端回调：拖放、Shift 快移、数字键交换最后都只表现为
     * 服务端把某一格填上了。所以这里逐格对比，**哪一格从空变成了武器**，就播一次放回动画。
     */
    private static final ItemStack[] RACK = new ItemStack[dev.gilgamesh.menu.TreasuryMenu.TREASURY_SLOTS];
    /** 当前对比的是哪个菜单实例（换界面 = 重新取快照）。 */
    private static AbstractContainerMenu lastMenu;
    /** 界面刚打开时服务端还要同步内容，这段时间只记快照、不触发放回。 */
    private static long rackArmedAt;

    static {
        java.util.Arrays.fill(RACK, ItemStack.EMPTY);
    }

    public static State state() {
        return state;
    }

    /**
     * 每客户端 tick 调一次：看**界面、光标手上的东西、武器架的变化**，推出当前状态。
     *
     * <p>状态驱动，不再靠"关界面的时候补一段动画"：
     * <pre>
     *   screen 不是宝库        → IDLE
     *   screen 是宝库          → GUI（手臂 + 门常驻）
     *   光标上拿着武器          → DRAG（武器从门里升出来）
     *   武器架某格刚多了武器    → PUT_IN（武器沿原路沉回门心）
     * </pre>
     */
    public static void update() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            enter(State.IDLE, minecraft);
            return;
        }

        boolean guiOpen = minecraft.screen instanceof dev.gilgamesh.client.gui.TreasuryScreen;
        boolean dragging = false;
        if (guiOpen) {
            ItemStack carried = player.containerMenu.getCarried();
            dragging = !carried.isEmpty() && dev.gilgamesh.item.GoldenTreasuryItem.isWeapon(carried);
            if (dragging) dragged = carried;
            // 先做对比：这一刻还是 DRAG，putIn() 才能拿到"武器现在停在哪"
            trackRack(player.containerMenu);
        } else {
            lastMenu = null;
        }

        State next = state;
        if (state == State.DEMO) {
            next = ageSeconds() > TOTAL ? State.IDLE : State.DEMO;
        } else if (state == State.PUT_IN) {
            // 还没沉完就又被拿起来 → 立刻切回 DRAG，别让剑一边沉一边被拖
            if (dragging) next = State.DRAG;
            else if (putInSeconds() > PUT_IN_SECONDS) next = guiOpen ? State.GUI : State.IDLE;
            else next = State.PUT_IN;
        } else if (dragging) {
            next = State.DRAG;
        } else if (guiOpen) {
            next = State.GUI;
        } else {
            next = State.IDLE;
        }
        enter(next, minecraft);
    }

    /**
     * 逐格对比武器架，发现「某一格从空变成武器」就播一次放回动画。
     *
     * <p>不挂在 {@code slotClicked} 上：Shift 快移、数字键交换这些路径根本不走鼠标点击，
     * 而它们最终都会落到"服务端把格子填上"这一步，所以盯内容最稳。
     */
    private static void trackRack(AbstractContainerMenu menu) {
        int slots = Math.min(RACK.length, menu.slots.size());
        if (menu != lastMenu) {
            // 换了个界面：重新取快照，并且先关掉一段时间 —— 开界面时服务端会整包同步，
            // 那不是"玩家放回去"，不能触发动画。
            lastMenu = menu;
            rackArmedAt = EffectClock.millis() + 600L;
            for (int i = 0; i < slots; i++) {
                RACK[i] = menu.getSlot(i).getItem().copy();
            }
            return;
        }

        boolean armed = EffectClock.millis() >= rackArmedAt;
        for (int i = 0; i < slots; i++) {
            ItemStack now = menu.getSlot(i).getItem();
            ItemStack before = RACK[i];
            if (ItemStack.matches(now, before)) continue;
            RACK[i] = now.isEmpty() ? ItemStack.EMPTY : now.copy();
            if (armed && before.isEmpty() && !now.isEmpty()
                    && dev.gilgamesh.item.GoldenTreasuryItem.isWeapon(now)) {
                putIn(now);
            }
        }
    }

    /** 从「界面里放回武器」到现在多久（秒）。 */
    private static double putInSeconds() {
        return (EffectClock.millis() - stateSince) / 1000.0D;
    }

    /**
     * 放回动画的入口：把武器从当前位置沿门面的「上」沉回门心，同时缩掉。
     *
     * <p>起点取"武器现在停在哪"（{@link #weapon()}），所以拖出来一点点就放回去时也不会跳。
     */
    public static void putIn(ItemStack stack) {
        if (stack.isEmpty() || !dev.gilgamesh.item.GoldenTreasuryItem.isWeapon(stack)) return;
        if (gate == null) return;

        double[] current = weapon();
        if (current == null) {
            putInFromLift = WEAPON_LIFT_TO;
            putInFromScale = WEAPON_SCALE;
        } else {
            Vec3 offset = new Vec3(current[0] - gateW.x, current[1] - gateW.y, current[2] - gateW.z);
            putInFromLift = Math.max(0.0D, offset.dot(gateUp));
            putInFromScale = (float) current[3];
        }

        dragged = stack.copy();
        state = State.PUT_IN;
        stateSince = EffectClock.millis();
        LOGGER.info("takeout state → PUT_IN: {}", stack.getHoverName().getString());
    }

    private static void enter(State next, Minecraft minecraft) {
        if (next == state) return;
        State previous = state;
        state = next;
        stateSince = EffectClock.millis();
        LOGGER.info("takeout state: {} → {}", previous, next);

        if (next == State.IDLE) {
            if (gate != null) {
                // 立刻收束：不能再"等寿命自然过期"，那要几百秒
                gate.expireIn(300L);
                gate = null;
            }
            dragged = ItemStack.EMPTY;
            return;
        }

        // 进入 GUI / DRAG / DEMO：锚点只算一次，开一扇门
        if (previous == State.IDLE || gate == null) {
            LocalPlayer player = minecraft.player;
            if (player == null) return;
            computeAnchors(player);
            gate = GateRenderer.addForeground(gateW, GATE_RADIUS, gateW.add(gateNormal),
                    600_000L);
        }
    }

    /** 从界面开始拖到现在多久（秒）。 */
    private static double dragSeconds() {
        return (EffectClock.millis() - stateSince) / 1000.0D;
    }

    public static void start(ItemStack primary, int total) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        stack = primary == null ? ItemStack.EMPTY : primary.copy();
        totalCount = total;
        computeAnchors(minecraft.player);
        if (gate == null) {
            gate = GateRenderer.addForeground(gateW, GATE_RADIUS, gateW.add(gateNormal), 600_000L);
        }
        state = State.DEMO;
        stateSince = EffectClock.millis();
        shotTaken = false;
        LOGGER.info("takeout: demo start {}", stack.getHoverName().getString());
    }

    /**
     * 静态调试：把「手臂 + 门 + 武器」摆在最终状态并**保持不动**，用来核对构图。
     * 再按一次关闭。
     */
    public static void toggleStatic() {
        if (staticMode) {
            clear();
            LOGGER.info("takeout: static mode off");
            return;
        }
        clear();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;

        ItemStack held = minecraft.player.getMainHandItem();
        stack = held.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD) : held.copy();
        staticMode = true;
        startMs = EffectClock.millis();
        computeAnchors(minecraft.player);

        Camera camera = minecraft.gameRenderer.getMainCamera();
        // 长寿命：静态展示期间不消失
        gate = GateRenderer.addForeground(gateW, GATE_RADIUS, gateW.add(gateNormal), 3_600_000L);
        LOGGER.info("takeout: static mode ON  hand={} gate={} （世界坐标）", handW, gateW);
    }

    public static void tick() {
        // 静态模式：不推进时间，只负责抓一张图给我核对
        if (staticMode) {
            if (!shotTaken && EffectClock.millis() - startMs > 900L) {
                shotTaken = true;
                Minecraft minecraft = Minecraft.getInstance();
                net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "takeout_static.png",
                        minecraft.getMainRenderTarget(), message -> {
                        });
                LOGGER.info("takeout: static screenshot saved");
            }
            return;
        }
        if (armedAt < 0L) {
            // 状态机是主驱动：界面开/关、拖不拖武器，全看这里
            update();

            // 拖动时自动截一张，用来核对"剑是不是从门心出来"
            if (state == State.DRAG && !shotTaken && dragSeconds() > 0.9D) {
                shotTaken = true;
                Minecraft minecraft = Minecraft.getInstance();
                try {
                    net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "takeout_drag.png",
                            minecraft.getMainRenderTarget(), message -> {
                            });
                    LOGGER.info("takeout: drag screenshot saved, gate={} normal={}",
                            String.format("%.3f/%.3f", gateW.x, gateW.z),
                            String.format("%.3f/%.3f/%.3f", gateNormal.x, gateNormal.y, gateNormal.z));
                } catch (RuntimeException failure) {
                    shotFailed = true;
                }
            }
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        long now = EffectClock.millis();

        // 自检：每局第一次播放时，在剑完全出来的那一刻截一张图（run/screenshots/takeout_auto.png）
        if (startMs >= 0L && !shotTaken && !shotFailed) {
            long age = now - startMs;
            if (age > 900L) {
                shotTaken = true;
                try {
                    net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "takeout_auto.png",
                            minecraft.getMainRenderTarget(), message -> {
                            });
                    LOGGER.info("takeout: auto screenshot saved (age={}ms)", age);
                } catch (RuntimeException failure) {
                    shotFailed = true;
                }
            }
        }

        if (startMs < 0L) {
            if (minecraft.level == null || minecraft.player == null) return;
            if (minecraft.screen != null) {
                armedAt = now;
                return;
            }
            if (!minecraft.options.getCameraType().isFirstPerson()) {
                LOGGER.info("takeout: skipped, not first person");
                clear();
                return;
            }
            if (now - armedAt < DELAY_MS) return;
            begin(minecraft, now);
            return;
        }

        if (age(now) > TOTAL * 1000.0D + 300.0D) clear();
    }

    private static void begin(Minecraft minecraft, long now) {
        startMs = now;
        LocalPlayer player = minecraft.player;
        if (player == null) {
            clear();
            return;
        }
        computeAnchors(player);

        long life = (long) (TOTAL * 1000.0D) + 400L;
        gate = GateRenderer.addForeground(gateW, GATE_RADIUS, gateW.add(gateNormal), life);

        Camera camera = minecraft.gameRenderer.getMainCamera();
        LOGGER.info("takeout: start {} hand={} gate={} (world, 只算一次)",
                stack.getHoverName().getString(), handW, gateW);
    }

    /** 世界坐标锚点：只算一次，之后不随镜头变化。 */
    private static Vec3 handW = Vec3.ZERO;
    private static Vec3 gateW = Vec3.ZERO;
    /** 门面法线（世界向量）：永远指向开界面那一刻的眼睛，所以门是竖着立在面前的。 */
    private static Vec3 gateNormal = new Vec3(0.0D, 0.0D, 1.0D);
    /** 门面内的「上」方向（世界向量）：武器只沿它运动，所以一定贴着门面往上。 */
    private static Vec3 gateUp = new Vec3(0.0D, 1.0D, 0.0D);

    /** 静态调试模式：保持在最终状态，不随时间推进。 */
    private static boolean staticMode;

    public static boolean isStatic() {
        return staticMode;
    }

    public static void clear() {
        armedAt = -1L;
        startMs = -1L;
        staticMode = false;
        state = State.IDLE;
        if (gate != null) {
            gate.expireIn(300L);
            gate = null;
        }
        stack = ItemStack.EMPTY;
    }

    public static boolean active() {
        return state != State.IDLE;
    }

    public static ItemStack stack() {
        if ((state == State.DRAG || state == State.PUT_IN) && !dragged.isEmpty()) return dragged;
        return stack;
    }

    public static float ageSeconds() {
        if (state == State.DEMO) return (EffectClock.millis() - stateSince) / 1000.0F;
        if (dragSeconds() > 0) return 1.0F;      // GUI/DRAG 都是"最终状态"
        return 0.0F;
    }

    private static long age(long now) {
        return startMs < 0L ? -1L : now - startMs;
    }

    // ------------------------------------------------------------ 每帧：门跟着镜头

    public static void renderGate(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (!active() || gate == null) return;
        // 位置在世界坐标里定死；朝向钉在"开界面那一刻的眼睛"上，所以门面正对玩家。
        // 注意 facing 是一个**点**（法线 = 该点 − 门心），别把法线当点传进去。
        gate.moveTo(gateW, gateW.add(gateNormal));
    }

    // ------------------------------------------------------------ 供手臂 / 武器用

    /** 手的视图空间位置（含抬起）：返回 {x, y, 距离}。 */
    public static double[] hand() {
        return new double[]{HAND_X, HAND_Y + lift(), HAND_DIST};
    }

    /** 手的世界坐标。 */
    public static Vec3 handWorld(Camera camera) {
        return handW;
    }

    /** 门心的世界坐标 = 手再往上抬 GATE_LIFT（门永远在手臂上方）。 */
    public static Vec3 gateWorld(Camera camera) {
        return gateW;
    }

    /** 门面的「上」方向（世界向量）。武器沿它上升，剑身也对齐它。 */
    public static Vec3 gateUp() {
        return gateUp;
    }

    /**
     * **只算一次**：从玩家当前的眼睛和视线，算出世界坐标里的锚点与门的朝向，之后不再动。
     *
     * <p>门是**竖着**立在面前的圆盘：法线从门心指向眼睛（所以正面朝你），
     * 门面内的「上」= 世界 +Y 在门面里的投影。武器只沿这个「上」运动，
     * 因此不管镜头俯仰，剑都是从门心正中往上走，不会斜着飘出门面。
     */
    private static void computeAnchors(LocalPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        // 水平右方向 = 视线 × 世界上方（朝 +Z 看时得到 -X，正是屏幕右）
        Vec3 right = look.cross(new Vec3(0.0D, 1.0D, 0.0D));
        right = right.lengthSqr() < 1.0E-6D ? new Vec3(1.0D, 0.0D, 0.0D) : right.normalize();

        handW = eye
                .add(look.scale(HAND_DIST))
                .add(right.scale(HAND_X))
                .add(0.0D, HAND_Y, 0.0D);
        gateW = handW.add(0.0D, GATE_LIFT, 0.0D);

        // 门面法线 = 门心 → 眼睛。这样门就"竖着挡在面前"，而不是平铺像张桌子。
        Vec3 normal = eye.subtract(gateW);
        gateNormal = normal.lengthSqr() < 1.0E-6D ? look.scale(-1.0D) : normal.normalize();

        // 世界 +Y 去掉法线分量 = 门面内的「上」；和 GateRenderer 里由 facing 算出的基完全一致。
        Vec3 up = new Vec3(0.0D, 1.0D, 0.0D).subtract(gateNormal.scale(gateNormal.y));
        gateUp = up.lengthSqr() < 1.0E-6D ? new Vec3(0.0D, 1.0D, 0.0D) : up.normalize();
    }

    /** 手是静止的：门和手重合，手一动门就跟着动，所以这里不做抬升。 */
    public static double lift() {
        return 0.0D;
    }

    /** 抓握程度 0..1，手臂用它做合拢。 */
    public static double grip() {
        // 放回：手从"握着"慢慢松开，剑才像是被放进门的
        if (state == State.PUT_IN) return 1.0D - smooth(putInSeconds() / PUT_IN_SECONDS);

        double t = ageSeconds();
        if (t < T_DESCEND) return 0.0D;
        if (t < T_GRAB) return smooth((t - T_DESCEND) / (T_GRAB - T_DESCEND));
        if (t < T_RETURN) return 1.0D;
        return 1.0D - smooth((t - T_RETURN) / (TOTAL - T_RETURN));
    }

    /**
     * 剑身上那层金光的强度 0..1（{@link TakeOutGlow} 用）。
     *
     * <p>冒头那一下最亮 —— 那是"宝具出鞘"的一瞬；抓稳之后收光，只留一点余辉。
     * 放回时反过来：按沉进门里的进度把光灭掉。
     */
    public static float glow() {
        if (state == State.PUT_IN) {
            double left = 1.0D - putInSeconds() / PUT_IN_SECONDS;
            return (float) (Math.max(0.0D, left) * 0.85D);
        }
        if (state != State.DRAG && state != State.DEMO) return 0.0F;

        double t = state == State.DRAG ? dragSeconds() : ageSeconds();
        if (t < T_OPEN) return 0.0F;
        double rise = smooth((t - T_OPEN) / (T_DESCEND - T_OPEN));
        double fade = t <= T_GRAB ? 1.0D : 1.0D - smooth((t - T_GRAB) / (TOTAL - T_GRAB));
        return (float) ((0.35D + 0.65D * rise) * fade);
    }

    /** 剑已经升出来多少 0..1：光柱长度跟着它一起长（放回时反过来缩）。 */
    public static float reveal() {
        if (state == State.PUT_IN) {
            return (float) Math.max(0.0D, 1.0D - putInSeconds() / PUT_IN_SECONDS);
        }
        double t = state == State.DRAG ? dragSeconds() : ageSeconds();
        return (float) smooth((t - T_OPEN) / (T_DESCEND - T_OPEN));
    }

    /**
     * 武器：{x,y,z,缩放} 全是**世界坐标**。
     *
     * <p>正方向（{@link State#DRAG}/{@link State#DEMO}）：起点是**门心**，沿门面的「上」
     * 笔直上升，同时由小放大 —— "从门的中心里被抽出来"。
     * 反方向（{@link State#PUT_IN}）：从当前位置沿同一条线沉回门心并缩掉 —— "塞回门里"。
     */
    public static double[] weapon() {
        if (state == State.PUT_IN) return putInWeapon();

        double t;
        if (state == State.DRAG) {
            t = dragSeconds();
            if (t > TOTAL) t = TOTAL;
        } else if (state == State.DEMO) {
            t = ageSeconds();
        } else {
            return null;
        }
        if (t < T_OPEN) return null;

        double k = smooth((t - T_OPEN) / (T_DESCEND - T_OPEN));
        double lift = WEAPON_LIFT_FROM + (WEAPON_LIFT_TO - WEAPON_LIFT_FROM) * k;
        // 放大比位移快一档：先"冒头"，再被抽出来，剑不会在半空里慢慢变大
        double grow = smooth((t - T_OPEN) / (T_DESCEND - T_OPEN) * 2.4D);
        double scale = WEAPON_SCALE_FROM + (WEAPON_SCALE - WEAPON_SCALE_FROM) * grow;
        return new double[]{
                gateW.x + gateUp.x * lift,
                gateW.y + gateUp.y * lift,
                gateW.z + gateUp.z * lift,
                scale};
    }

    /** 放回：沿门的「上」从起点沉到门心，同时缩到比"冒头"还小，最后消失在门的辉光里。 */
    private static double[] putInWeapon() {
        double t = putInSeconds();
        if (t >= PUT_IN_SECONDS) return null;
        double k = smooth(t / PUT_IN_SECONDS);
        double lift = putInFromLift * (1.0D - k);
        double vanish = WEAPON_SCALE_FROM * 0.6D;
        double scale = putInFromScale + (vanish - putInFromScale) * k;
        return new double[]{
                gateW.x + gateUp.x * lift,
                gateW.y + gateUp.y * lift,
                gateW.z + gateUp.z * lift,
                scale};
    }

    /** 武器是否已经"长完"、该交回原版渲染了。留到整段动画结束才交接，否则手里没剑时会空一大截。 */
    public static boolean handedOff() {
        return active() && ageSeconds() >= TOTAL - 0.05D;
    }

    /** 视图空间 → 相机的相对位移（世界方向上的向量）。 */
    public static Vec3 toWorld(Camera camera, double x, double y, double dist) {
        Vector3f look = camera.getLookVector();
        Vector3f up = camera.getUpVector();
        Vector3f left = camera.getLeftVector();
        Vec3 forward = new Vec3(look.x(), look.y(), look.z());
        Vec3 upV = new Vec3(up.x(), up.y(), up.z());
        Vec3 right = new Vec3(-left.x(), -left.y(), -left.z());
        return forward.scale(dist).add(right.scale(x)).add(upV.scale(y));
    }

    private static double lerp(double a, double b, double k) {
        return a + (b - a) * k;
    }

    private static double smooth(double k) {
        k = Math.max(0.0D, Math.min(1.0D, k));
        return k * k * (3.0D - 2.0D * k);
    }
}
