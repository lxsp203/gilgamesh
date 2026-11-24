package dev.gilgamesh.client.gate;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.gilgamesh.client.render.Billboard;
import dev.gilgamesh.client.render.EffectClock;
import dev.gilgamesh.client.render.GlState;
import dev.gilgamesh.client.render.RenderBuffers;
import dev.gilgamesh.core.GateLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.util.ArrayList;
import java.util.List;

/**
 * 鐜嬩箣璐㈠疂涔嬮棬鐨勬覆鏌撶绾裤€?
 *
 * <p>涓ゆ寮忥細
 * <ol>
 *   <li>闂ㄦ壒娆″厛鐢昏繘绂诲睆鐩爣锛堟繁搴︿粠涓荤敾闈?blit 杩囨潵锛屼繚鐣欓伄鎸★級锛?/li>
 *   <li>鍏ㄥ睆鍚堟垚 pass 鎸夈€屾殫瑙?+ gamma 缂栫爜銆嶈创鍥炰富鐢婚潰銆?/li>
 * </ol>
 *
 * <p>涓€甯у彧鎻愪氦涓ゆ draw call锛氭墍鏈夐棬鍦ㄥ悓涓€涓?QUADS 鎵规閲岋紝
 * 姣忔墖闂ㄧ殑 seed / 鍙樹綋 / 鐢熷懡鍛ㄦ湡 / 閫忔槑搴﹂€氳繃椤剁偣鑹插甫杩涚墖鍏冪潃鑹插櫒锛?
 * 鍥犳闂ㄥ闂ㄥ皯閮戒笉澧炲姞鎻愪氦娆℃暟銆?
 *
 * <p>濡傛灉鍚堟垚鐫€鑹插櫒娌″姞杞芥垚鍔燂紝鑷姩閫€鍥炪€岀洿鎺ョ敾杩涗富鐢婚潰銆嶇殑鑰佽矾寰勶紝鍔熻兘涓嶄細涓€?
 */
public final class GateRenderer {
    private static final int MAX_GATES = 64;
    /** 门的厚度（相对半径）。0 是纯平面，0.18 侧看能看出桶身。 */
    private static final float THICKNESS = 0.18F;
    /** 侧壁分段数：16 段在这个尺度下已经看不出棱。 */
    private static final int SIDE_SEGMENTS = 16;
    private static final List<Gate> GATES = new ArrayList<>();
    /** 楗板搧鑳屽悗鐨勫父椹婚棬锛岀敱 {@link TreasuryGates} 姣?tick 閲嶅缓銆?*/
    private static final List<Gate> TREASURY = new ArrayList<>();

    public static void setTreasury(List<Gate> gates) {
        TREASURY.clear();
        TREASURY.addAll(gates);
    }

    public static int treasuryCount() {
        return TREASURY.size();
    }

    private static ShaderInstance shader;
    /** 液态金的颜色/法线贴图（自己生成，见 tools/make_liquid_texture.py）。 */
    private static net.minecraft.client.renderer.texture.AbstractTexture liquidColor;
    private static net.minecraft.client.renderer.texture.AbstractTexture liquidNormal;
    private static boolean liquidLoaded;
    private static ShaderInstance composite;
    private static ClientLevel world;
    /** 鏁翠綋浜害锛?50 鎵囬棬鏄姞娉曟贩鍚堬紝鍙犲湪涓€璧峰緢瀹规槗杩囨洕锛屾墍浠ュ帇浣庡崟鎵囩殑璐＄尞銆?*/
    /** 鏁翠綋浜害锛?50 鎵囬棬鏄姞娉曟贩鍚堬紝鍙犲湪涓€璧峰緢瀹规槗杩囨洕锛屾墍浠ュ帇浣庡崟鎵囩殑璐＄尞銆?*/
    private static float intensity = 1.0F;
    /** 璋冭瘯锛氳烦杩囩灞?+ 鍚堟垚锛岀洿鎺ョ敾杩涗富鐢婚潰銆傞粯璁ゅ叧闂?鈥斺€?璧扮灞?鍚堟垚鎵嶆湁鏆楄涓?gamma銆?*/
    private static boolean direct = true;
    /** 璋冭瘯锛氶棬蹇界暐娣卞害锛岀┛澧欏彲瑙併€傜敤鏉ユ帓闄ゅ湴褰㈤伄鎸°€?*/
    private static boolean noDepth = false;
    /** 璋冭瘯锛氫笉鐢ㄨ嚜瀹氫箟鐫€鑹插櫒锛屾敼鐢ㄥ師鐗?position_color 鐢荤函鑹叉柟鍧楋紝鐢ㄦ潵浜屽垎銆屽嚑浣曘€嶅拰銆岀潃鑹插櫒銆嶃€?*/
    private static boolean solid = false;
    /** 娉涘厜寮€鍏炽€傞粯璁ゅ叧闂?鈥斺€?鍏堟妸"闂ㄦ湰韬兘涓嶈兘鏄剧ず"纭涓嬫潵锛屽啀閫愮骇鎵撳紑銆?*/
    /** 泛光强度：三级模糊叠加后的权重，0 等于关掉。 */
    private static final float BLOOM_STRENGTH = 0.22F;
    /** 泛光开关。默认开 —— 液态金的"发光厚度"主要靠它。 */
    private static boolean bloomEnabled = true;
    /** 鎬诲紑鍏筹細鏁存闂ㄧ殑娓叉煋閮戒笉璺戯紝鐢ㄦ潵纭榛戝睆鏄笉鏄垜浠殑 pass 閫犳垚鐨勩€?*/
    private static boolean disabled = false;
    /** 璋冭瘯锛氬湪 NDC 閲岄摵涓€涓叏灞忔柟鍧楋紝涓嶇粡杩囦换浣曠煩闃碉紝楠岃瘉銆宒raw call 鍒板簳鏈夋病鏈夎惤鍒颁富鐢婚潰銆嶃€?*/
    private static boolean hud = false;
    private static long lastDebug;
    private static long lastDiag;
    private static long lastBlackShot;
    private static long lastTrace;

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("gilgamesh");

    private GateRenderer() {
    }

    public static boolean toggleDirect() {
        direct = !direct;
        return direct;
    }

    /** 璋冭瘯锛氭暣娈甸棬娓叉煋鎬诲紑鍏炽€傚叧鎺夊悗搴旀仮澶嶆垚"鍘熺増鐢婚潰"锛岀敤鏉ヤ簩鍒嗛粦灞忔潵婧愩€?*/
    public static boolean toggleDisabled() {
        disabled = !disabled;
        return disabled;
    }

    public static boolean toggleNoDepth() {
        noDepth = !noDepth;
        return noDepth;
    }

    public static boolean toggleSolid() {
        solid = !solid;
        return solid;
    }

    public static boolean toggleHud() {
        hud = !hud;
        return hud;
    }

    private static void debug(RenderLevelStageEvent event, Vec3 camera, Matrix4f viewProjection,
                              boolean deferred, int quads, long now) {
        if (now - lastDebug < 2000L) return;
        lastDebug = now;

        LocalPlayer player = Minecraft.getInstance().player;
        Vec3 playerFeet = player != null ? player.position() : Vec3.ZERO;

        // 缁熻鏈夊灏戞墖闂ㄨ惤鍦ㄨ閿ュ唴锛?0 璇存槑灞忓箷涓婂簲璇ユ湁涓滆タ锛?0 璇存槑鏈濆悜/浣嶇疆涓嶅
        int inFrustum = 0;
        for (Gate gate : TREASURY) {
            org.joml.Vector4f clip = new org.joml.Vector4f(
                    (float) (gate.center.x - camera.x),
                    (float) (gate.center.y - camera.y),
                    (float) (gate.center.z - camera.z), 1.0F);
            viewProjection.transform(clip);
            if (clip.w > 0.0001F && Math.abs(clip.x) <= clip.w && Math.abs(clip.y) <= clip.w) inFrustum++;
        }

        dev.gilgamesh.util.Debug.log("gate debug: treasury={} transient={} deferred={} quads={} inFrustum={} cam=({},{},{})",
                TREASURY.size(), GATES.size(), deferred, quads, inFrustum,
                (float) camera.x, (float) camera.y, (float) camera.z);
    }

    /** 懒加载两张液态金贴图，并塞进着色器的采样器。 */
    private static void bindLiquidTextures() {
        if (!liquidLoaded) {
            liquidLoaded = true;
            try {
                net.minecraft.client.renderer.texture.TextureManager manager =
                        Minecraft.getInstance().getTextureManager();
                liquidColor = manager.getTexture(new net.minecraft.resources.ResourceLocation(
                        dev.gilgamesh.GilgameshVfx.ID, "textures/effect/liquid_gold.png"));
                liquidNormal = manager.getTexture(new net.minecraft.resources.ResourceLocation(
                        dev.gilgamesh.GilgameshVfx.ID, "textures/effect/liquid_gold_n.png"));
            } catch (Throwable failure) {
                LOGGER.warn("液态金贴图加载失败，门会退回程序化材质", failure);
            }
        }
        if (liquidColor != null) shader.setSampler("LiquidSampler", liquidColor);
        if (liquidNormal != null) shader.setSampler("LiquidNormal", liquidNormal);
    }

    public static void setShader(ShaderInstance value) {
        shader = value;
    }

    public static void setComposite(ShaderInstance value) {
        composite = value;
    }

    public static void setIntensity(float value) {
        intensity = value;
    }

    public static int count() {
        return GATES.size();
    }

    public static Gate add(Vec3 center, float radius, float seed, float variant, long lifeMs) {
        if (GATES.size() >= MAX_GATES) GATES.remove(0);
        Gate gate = new Gate(center, radius, seed, variant, EffectClock.millis(), Math.max(250L, lifeMs));
        GATES.add(gate);
        return gate;
    }

    public static void clear() {
        GATES.clear();
    }

    /**
     * 鎵归噺寮€闂紙杞荤偣鍥存潃鐢級銆?
     *
     * @param centre 杩欏湀闂ㄧ殑鐞冨績锛涙瘡鎵囬棬鐨勬硶绾块兘鎸囧悜瀹冿紝鎵€浠ラ棬鏄啿鐫€鐚庣墿寮€鐨勶紝
     *               涓嶄細琚敾鎴愰潰鍚戠帺瀹剁殑骞垮憡鐗?
     */
    public static void addMany(List<Vec3> positions, Vec3 centre, long lifeMs) {
        for (Vec3 position : positions) {
            // 涓婇檺缁欒冻锛氫竴娆￠綈灏?32 鎵囥€佸ぉ涔嬮攣涓€娆?16 鎵囷紝鑻ヤ笂闄愬お灏忎細鎶婅繕娌″埌鏈熺殑闂?
            // 鎸ゆ帀锛岀湅璧锋潵灏辨槸鈥滈棬鍏堟秷澶便€侀摼杩樺湪鈥濄€傛甯镐細鑷姩杩囨湡鍥炴敹銆?
            if (GATES.size() >= 512) GATES.remove(0);
            GATES.add(new Gate(position, 0.62F, (float) Math.random(), 0.5F,
                    EffectClock.millis(), lifeMs, false, centre));
        }
    }

    /** 鎹笘鐣屾垨鏃堕棿鍒版湡鏃舵竻鐞嗐€傛瘡瀹㈡埛绔?tick 璋冧竴娆°€?*/
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != world) {
            clear();
            world = minecraft.level;
        }
        long now = EffectClock.millis();
        GATES.removeIf(gate -> gate.expired(now));
    }

    public static void render(RenderLevelStageEvent event) {
        // 蹇呴』鍦?AFTER_PARTICLES锛氳繖涓樁娈?LevelRenderer 鐨?PoseStack 杩樺仠鍦ㄣ€屾憚鍍忔満瑙嗗浘鐭╅樀銆嶏紝
        // 鍒颁簡 AFTER_LEVEL 宸茬粡琚?pop 鍥炲崟浣嶇煩闃碉紝鎷垮埌鐨勫Э鎬佹槸瀹屽叏閿欑殑銆?
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (disabled) return;
        if ((shader == null && !solid) || (GATES.isEmpty() && TREASURY.isEmpty())) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;

        Vec3 camera = event.getCamera().getPosition();
        Billboard billboard = Billboard.facing(event.getCamera());
        long now = EffectClock.millis();
        Matrix4f view = new Matrix4f(event.getPoseStack().last().pose());
        Matrix4f viewProjection = new Matrix4f(event.getProjectionMatrix()).mul(view);

        // 门墙挂在玩家身后 2.5~5.5 格，而第三人称后视的相机正好在身后 4 格 ——
        // 镜头直接落在门墙内部，几十扇门贴着镜头，画出来就是"世界一片黑、HUD 还在"。
        // 第一人称看不到背后，后视相机又在墙里，这两种机位都不画这面墙；
        // 只有前视（F5 两次）和观察者视角才会看到它。
        net.minecraft.client.CameraType cameraType = minecraft.options.getCameraType();
        boolean firstPerson = cameraType.isFirstPerson();
        boolean cameraInsideWall = cameraType == net.minecraft.client.CameraType.THIRD_PERSON_BACK;
        float treasuryAlpha = (firstPerson || cameraInsideWall)
                ? 0.0F : TreasuryGates.alpha(event.getPartialTick());

        // 娌℃湁浠讳綍鍙鐨勯棬鏃讹紝杩炵灞忓拰鍚堟垚閮戒笉璇ョ 鈥斺€?涓€娆″叏灞忓悎鎴愯冻浠ユ妸鐢婚潰鍒烽粦銆?
        boolean anythingToDraw = !GATES.isEmpty() || (treasuryAlpha > 0.002F && !TREASURY.isEmpty());
        if (!anythingToDraw) {
            diag(false, false, 0.0F);
            return;
        }

        boolean deferred = composite != null && !direct && !solid && GateFramebuffer.ensure(minecraft);

        if (!deferred) {
            drawGates(viewProjection, camera, billboard, now, treasuryAlpha);
            debug(event, camera, viewProjection, false, TREASURY.size() + GATES.size(), now);
            diag(false, false, treasuryAlpha);
            return;
        }

        // 娉涘厜鐩爣鍦ㄨ繖閲屽垱寤猴紙鍙兘鏀圭粦甯х紦鍐诧級锛屽繀椤诲彂鐢熷湪闂ㄥ眰 pass 涔嬪墠锛?
        // 鍚﹀垯涓€旀敼缁戜細鎶婃暣甯х殑鐩爣寮勪贡 鈥斺€?杩欐槸榛戝睆鐨勭洿鎺ユ潵婧愩€?
        int targetId = GateFramebuffer.target().frameBufferId;
        int boundAfterBegin = -1;
        int[] afterGate = null;
        int[] layerCenter = null;
        // glReadPixels 会强制同步、打断流水线，只在真的要写日志的那一帧读
        boolean tracing = now - lastTrace >= 2000L;
        try {
            GateFramebuffer.begin(minecraft);
            boundAfterBegin = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
            drawGates(viewProjection, camera, billboard, now, treasuryAlpha);
            // 还绑在离屏图上时回读：这就是 gate.fsh 真正写进去的颜色
            if (tracing) layerCenter = GateFramebuffer.readCenter();
        } finally {
            // 鏃犺涓棿鍑轰粈涔堥敊锛岄兘瑕佹妸娓叉煋鐩爣鍒囧洖涓荤敾闈紝鍚﹀垯鏁翠釜瀹㈡埛绔細榛戝睆銆?
            GateFramebuffer.end();
        }
        afterGate = tracing ? readCenter() : null;

        // 娉涘厜閾惧彧澶勭悊闂ㄥ眰锛涘け璐ユ椂鍚堟垚浼氶€€鍥炴棤娉涘厜璺緞锛岄棬鏈韩涓嶄細娑堝け銆?
        // 三级泛光：门层是 RGBA16F，>1 的部分才能"淌"出来
        GateBloom.ensure(minecraft);
        boolean bloom = bloomEnabled && GateBloom.build(GateFramebuffer.target());

        // 泛光 pass 会把渲染目标切走，合成之前必须回到主画面
        minecraft.getMainRenderTarget().bindWrite(true);
        GateComposite.draw(composite, GateFramebuffer.target(),
                bloom ? GateBloom.target(0) : null,
                bloom ? GateBloom.target(1) : null,
                bloom ? GateBloom.target(2) : null,
                bloom ? BLOOM_STRENGTH : 0.0F);
        debug(event, camera, viewProjection, true, TREASURY.size() + GATES.size(), now);
        trace(targetId, boundAfterBegin, layerCenter, afterGate, tracing ? readCenter() : null);
        diag(true, bloomEnabled, treasuryAlpha);
    }

    /** 璇诲綋鍓嶏紙涓伙級甯х紦鍐蹭腑蹇冧竴涓儚绱狅紱鐢ㄦ潵鐪嬫垜浠殑 pass 鏈夋病鏈夋妸鐢婚潰鍒烽粦銆?*/
    private static int[] readCenter() {
        int[] viewport = new int[4];
        org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
        java.nio.ByteBuffer pixel = org.lwjgl.BufferUtils.createByteBuffer(4);
        org.lwjgl.opengl.GL11.glReadPixels(Math.max(0, viewport[2] / 2), Math.max(0, viewport[3] / 2), 1, 1,
                org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, pixel);
        return new int[]{pixel.get(0) & 0xFF, pixel.get(1) & 0xFF, pixel.get(2) & 0xFF};
    }

    /**
     * 闂ㄥ眰 pass 鐨勫垎姝ヨ拷韪細鐩爣鏄摢寮?FBO銆佺粦瀹氬悗瀹為檯鏄摢寮犮€侀棬灞?pass 涔嬪悗涓庡悎鎴愪箣鍚庝腑蹇冨儚绱犵殑棰滆壊銆?
     *
     * <p>濡傛灉 boundAfterBegin 涓嶇瓑浜?target锛岃鏄庣灞忕粦瀹氬け璐ャ€乧lear 娓呭埌浜嗕富鐢婚潰 鈥斺€?閭ｅ氨鏄粦灞忔湰韬€?
     */
    private static void trace(int targetId, int boundAfterBegin, int[] layerCenter,
                              int[] afterGate, int[] afterComposite) {
        long now = EffectClock.millis();
        if (now - lastTrace < 2000L) return;
        lastTrace = now;
        LOGGER.info("trace: target={} boundAfterBegin={} layer={} afterGate={} afterComposite={}",
                targetId, boundAfterBegin, fmt(layerCenter), fmt(afterGate), fmt(afterComposite));
    }

    private static String fmt(int[] rgb) {
        return rgb == null ? "null" : "(" + rgb[0] + "," + rgb[1] + "," + rgb[2] + ")";
    }

    /**
     * 姣忎袱绉掑線鏃ュ織鍐欎竴琛岃嚜妫€锛氳繖涓€甯ц蛋鐨勬槸鍝潯璺緞銆佸綋鍓嶇粦瀹氱殑甯х紦鍐层€佽鍙ｃ€丟L error銆?
     *
     * <p>榛戝睆鎺掓煡闈犺倝鐪肩寽娌℃湁鎰忎箟锛屾湁杩欏嚑椤瑰氨鑳界洿鎺ュ畾浣嶆槸銆岀敾鍒板埆鐨?FBO 涓娿€嶈繕鏄€孏L 鎶ラ敊銆嶃€?
     * 姝ｅ父鎯呭喌涓?err 搴旇涓€鐩存槸 0銆?
     */
    private static void diag(boolean deferred, boolean bloom, float treasuryAlpha) {
        long now = EffectClock.millis();
        if (now - lastDiag < 500L) return;
        lastDiag = now;

        Minecraft minecraft = Minecraft.getInstance();
        int fbo = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        int[] viewport = new int[4];
        org.lwjgl.opengl.GL11.glGetIntegerv(org.lwjgl.opengl.GL11.GL_VIEWPORT, viewport);
        int error = org.lwjgl.opengl.GL11.glGetError();
        org.lwjgl.opengl.GL11.glGetError();

        // 当前绑定缓冲的中心
        int[] bound = readPixel(viewport);

        // 显式读主画面：和「当前绑定」对照，能分清是世界没画进去，还是画到了别的 FBO
        com.mojang.blaze3d.pipeline.RenderTarget main = minecraft.getMainRenderTarget();
        main.bindRead();
        int[] mainCenter = readPixel(new int[]{0, 0, main.width, main.height});
        main.unbindRead();

        String screen = minecraft.screen == null ? "-" : minecraft.screen.getClass().getSimpleName();
        boolean black = mainCenter != null
                && mainCenter[0] + mainCenter[1] + mainCenter[2] <= 8;
        if (black) {
            LOGGER.warn("BLACK main fbo: bound={} viewport={}x{} screen={} paused={} level={} pos={} dim={}",
                    fbo, viewport[2], viewport[3], screen, minecraft.isPaused(),
                    minecraft.level != null,
                    minecraft.player == null ? "?" : minecraft.player.blockPosition().toShortString(),
                    minecraft.level == null ? "?" : minecraft.level.dimension().location());
            if (now - lastBlackShot > 5000L) {
                lastBlackShot = now;
                net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "black_frame.png",
                        minecraft.getMainRenderTarget(), message -> {
                        });
            }
        }

        LOGGER.info("diag: deferred={} bloom={} treasuryAlpha={} fbo={} viewport={}x{} err={} bound={} main={} screen={} paused={}",
                deferred, bloom, treasuryAlpha, fbo, viewport[2], viewport[3], error,
                fmt(bound), fmt(mainCenter), screen, minecraft.isPaused());
    }

    private static int[] readPixel(int[] rect) {
        if (rect[2] <= 0 || rect[3] <= 0) return null;
        java.nio.ByteBuffer pixel = org.lwjgl.BufferUtils.createByteBuffer(4);
        org.lwjgl.opengl.GL11.glReadPixels(Math.max(0, rect[0] + rect[2] / 2), Math.max(0, rect[1] + rect[3] / 2),
                1, 1, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, pixel);
        return new int[]{pixel.get(0) & 0xFF, pixel.get(1) & 0xFF, pixel.get(2) & 0xFF};
    }

    private static boolean bloomReported;

    private static void reportBloomFailure(Throwable failure) {
        if (bloomReported) return;
        bloomReported = true;
        LOGGER.warn("闂ㄧ殑娉涘厜閾惧嚭閿欙紝鏈抚璧烽€€鍥炴棤娉涘厜璺緞", failure);
    }

    /** 璋冭瘯锛氬叧鎺夋硾鍏夛紝鐢ㄦ潵浜屽垎銆岄粦灞忔槸涓嶆槸娉涘厜寮曡捣鐨勩€嶃€?*/
    public static boolean toggleBloom() {
        bloomEnabled = !bloomEnabled;
        return bloomEnabled;
    }

    /** 闂ㄩ潰鏈濆悜锛氱敤鍐荤粨鐨勮韩浣撴湞鍚戠畻姘村钩鍙宠酱锛岀珫鐩存柟鍚戝氨鏄笘鐣?+Y銆?*/
    private static Vec3 ringRight() {
        return GateLayout.right(TreasuryGates.poseYaw());
    }

    /**
     * 鐜╁鎵€鍦ㄤ綅缃殑涓栫晫浜害 0..1锛堝惈鏄煎涓庢柟鍧楀厜锛夈€?
     *
     * <p>闂ㄦ湰韬槸鑷彂鍏夛紝浣嗘暣灞忛兘鏄函浜殑璇濅細鏄惧緱婕傛诞鍦ㄤ笘鐣屼箣涓婏紱
     * 娲炵┐閲岀暐寰彁浜€佺櫧澶╃暐鏀讹紝瑙傛劅鏇磋创鍦般€?
     */
    private static float ambient() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return 1.0F;
        int light = minecraft.level.getMaxLocalRawBrightness(minecraft.player.blockPosition());
        return Math.max(0.0F, Math.min(1.0F, light / 15.0F));
    }

    private static void drawGates(Matrix4f viewProjection, Vec3 camera, Billboard billboard, long now,
                                  float treasuryAlpha) {
        if (solid) {
            drawSolid(camera, billboard, treasuryAlpha);
            return;
        }
        try (GlState ignored = new GlState()) {
            shader.safeGetUniform("ViewProjection").set(viewProjection);
            shader.safeGetUniform("Time").set(EffectClock.seconds());
            shader.safeGetUniform("Intensity").set(intensity);
            // 闂ㄦ槸鑷彂鍏夌殑锛屼絾鍦ㄤ几鎵嬩笉瑙佷簲鎸囩殑鍦版柟鏁村睆绾寒浼氬儚璐寸焊锛?
            // 鐢ㄧ帺瀹舵墍鍦ㄤ綅缃殑涓栫晫浜害鍋氫竴鐐圭偣姝ｅ悜琛ュ伩銆?
            shader.safeGetUniform("Ambient").set(ambient());

            RenderSystem.setShader(() -> shader);
            bindLiquidTextures();
            if (noDepth) {
                RenderSystem.disableDepthTest();
            } else {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
            }
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            // 直绘模式下门是画进 8 位主画面的：用预乘 alpha 混合，
            // 门才能实心挡住天空（GL_MAX 只能提亮，白天会被天空完全盖掉）。
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // alpha 混合必须从远到近画，否则叠放顺序会错
            // 第三人称后视：相机就在门墙深度里，任何一扇门贴着镜头都会糊住整个画面，
            // 所以这个机位连临时门（齐射/围杀）也一起不画。
            boolean cameraInsideWall = Minecraft.getInstance().options.getCameraType()
                    == net.minecraft.client.CameraType.THIRD_PERSON_BACK;
            List<Gate> transientSorted = new ArrayList<>(cameraInsideWall ? List.of() : GATES);
            transientSorted.sort((a, b) -> Double.compare(b.center.distanceToSqr(camera), a.center.distanceToSqr(camera)));
            for (Gate gate : transientSorted) {
                append(buffer, gate, camera, billboard, now);
            }
            // 闂ㄩ樀锛氳汉鍦ㄧ帺瀹惰韩鍚庣殑绔栫洿骞抽潰閲岋紝鏈濆悜鐢卞喕缁撶殑鏈濆悜鍐冲畾锛屼笉璺熺浉鏈恒€?
            Vec3 ringRight = ringRight();
            Vec3 ringUp = new Vec3(0.0D, 1.0D, 0.0D);
            List<Gate> treasurySorted = new ArrayList<>(TREASURY);
            treasurySorted.sort((a, b) -> Double.compare(b.center.distanceToSqr(camera), a.center.distanceToSqr(camera)));
            for (Gate gate : treasurySorted) {
                appendAxis(buffer, gate, camera, ringRight, ringUp, now, treasuryAlpha);
            }
            BufferBuilder.RenderedBuffer mesh = buffer.end();
            if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
            else mesh.release();
        }
    }

    /**
     * 璋冭瘯鐢細鎷垮師鐗?position_color 鐫€鑹插櫒鎶婂悓鏍风殑鍥涜竟褰㈢敾鎴愬崐閫忔槑閲戣壊銆?
     *
     * <p>瀹冨拰姝ｅ紡璺緞鍏辩敤鎽勫儚鏈恒€佹湞鍚戙€佷綅缃紝鍞竴鍖哄埆鏄笉缁忚繃鑷畾涔夌潃鑹插櫒銆?
     * 鎵€浠ャ€岃繖閲岃兘鐪嬪埌銆佹寮忚矾寰勭湅涓嶅埌銆嶅氨绛変簬鎶婇棶棰橀攣瀹氬湪鐗囧厓鐫€鑹插櫒鐨勮緭鍑轰笂銆?
     */
    private static void drawSolid(Vec3 camera, Billboard billboard, float treasuryAlpha) {
        try (GlState ignored = new GlState()) {
            RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();

            BufferBuilder buffer = RenderBuffers.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            if (hud) {
                // 璐村湪闀滃ご鍓?0.4 鏍肩殑澶ф柟鍧楋細鍙鍧愭爣绯诲拰 draw call 閫氱潃锛屽畠蹇呯劧绯婃弧灞忓箷銆?
                Vec3 forward = billboard.right().cross(billboard.up()).normalize();
                Gate probe = new Gate(forward.scale(0.4), 0.6F, 0.0F, 0.0F, EffectClock.millis(), 1000L);
                solidQuad(buffer, probe, Vec3.ZERO, billboard.right(), billboard.up(), 0.0F, 1.0F, 1.0F, 0.5F);
            }
            for (Gate gate : GATES) {
                solidQuad(buffer, gate, camera, billboard.right(), billboard.up(), 0.55F, 0.95F, 1.0F, 0.35F);
            }
            Vec3 ringRight = ringRight();
            Vec3 ringUp = new Vec3(0.0D, 1.0D, 0.0D);
            for (Gate gate : TREASURY) {
                solidQuad(buffer, gate, camera, ringRight, ringUp, 1.0F, 0.78F, 0.18F, 0.45F * treasuryAlpha);
            }
            BufferBuilder.RenderedBuffer mesh = buffer.end();
            if (!mesh.isEmpty()) BufferUploader.drawWithShader(mesh);
            else mesh.release();
        }
    }

    private static void solidQuad(BufferBuilder buffer, Gate gate, Vec3 camera, Vec3 rightAxis, Vec3 upAxis,
                                  float red, float green, float blue, float alpha) {
        Vec3 center = gate.center.subtract(camera);
        Vec3 right = rightAxis.scale(gate.radius);
        Vec3 up = upAxis.scale(gate.radius);
        buffer.vertex((float) (center.x - right.x - up.x), (float) (center.y - right.y - up.y), (float) (center.z - right.z - up.z)).color(red, green, blue, alpha).endVertex();
        buffer.vertex((float) (center.x - right.x + up.x), (float) (center.y - right.y + up.y), (float) (center.z - right.z + up.z)).color(red, green, blue, alpha).endVertex();
        buffer.vertex((float) (center.x + right.x + up.x), (float) (center.y + right.y + up.y), (float) (center.z + right.z + up.z)).color(red, green, blue, alpha).endVertex();
        buffer.vertex((float) (center.x + right.x - up.x), (float) (center.y + right.y - up.y), (float) (center.z + right.z - up.z)).color(red, green, blue, alpha).endVertex();
    }

    /** 鍐欏叆涓€鎵囬棬鐨勫洓涓銆倁v 鐩存帴鐢?-1..1 鐨勫眬閮ㄥ潗鏍囷紝鐗囧厓閲屽彇 length 灏辨槸鍦嗗崐寰勩€?*/
    private static void append(BufferBuilder buffer, Gate gate, Vec3 camera, Billboard billboard, long now) {
        float alpha = gate.alpha(now);
        if (alpha <= 0.002F) return;
        float age = gate.age01(now);
        // 闂ㄧ殑涓栫晫鍧愭爣鐢辩帺瀹跺疄浣撳喅瀹氾紙瑙?GateLayout锛夛紱杩欓噷鍑?camera 鍙槸鎶婁笘鐣屽潗鏍?
        // 鎹㈠埌瑙嗗浘绌洪棿锛屽洜涓鸿鍥剧煩闃垫湰韬笉甯﹀钩绉汇€傚畠涓嶅弬涓庛€岄棬鐢诲湪鍝€嶇殑鍐崇瓥銆?
        Vec3 center = gate.center.subtract(camera);

        Vec3 rightAxis;
        Vec3 upAxis;
        if (gate.facing != null) {
            // 鏈夋寚瀹氭湞鍚戯細闂ㄩ潰娉曠嚎鎸囧悜鐩爣鐐癸紙渚嬪琚洿鏉€鐨勯偅鍙敓鐗╋級
            Vec3 normal = gate.facing.subtract(gate.center);
            if (normal.lengthSqr() < 1.0E-6D) {
                normal = billboard.right().cross(billboard.up());
            }
            normal = normal.normalize();
            Vec3 helper = Math.abs(normal.y) > 0.9D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            rightAxis = normal.cross(helper).normalize();
            upAxis = rightAxis.cross(normal).normalize();
        } else {
            rightAxis = billboard.right();
            upAxis = billboard.up();
        }

        // 涓€鎵归棬鍚屾椂鍑虹幇锛堣交鐐?32 鎵?/ 澶╀箣閿?16 鎵囷級锛氬叡鐢ㄤ竴涓?220ms 鐨勫脊鍑哄姩鐢伙紝涓嶅仛閿欏紑
        float open = Math.min(1.0F, Math.max(0.0F, (now - gate.bornMs) / 220.0F));
        if (open <= 0.001F) return;
        float eased = open * open * (3.0F - 2.0F * open);
        float pop = 0.35F + 0.65F * eased;
        alpha *= eased;

        emitGate(buffer, center, rightAxis, upAxis, gate.radius * pop, gate, age, alpha);
    }

    /** 鐢ㄧ粰瀹氫袱涓酱鍐欎竴鎵囬棬锛堥棬闃电敤锛氳酱鏉ヨ嚜鍐荤粨鐨勬湞鍚戯級銆?*/
    private static void appendAxis(BufferBuilder buffer, Gate gate, Vec3 camera, Vec3 rightAxis, Vec3 upAxis,
                                   long now, float alphaScale) {
        if (alphaScale <= 0.002F) return;
        float alpha = gate.alpha(now) * alphaScale;
        if (alpha <= 0.002F) return;

        // 闂ㄩ樀锛?50 鎵囷級涓€鎵囨帴涓€鎵囧嚭鐜帮細鐢?appearMs 鍋?1.4 绉掔殑闅忔満閿欏紑锛?
        // 姣忔墖闂ㄤ粠 35% 澶у皬寮瑰埌婊″昂瀵搞€佷寒搴︿粠 0 璧枫€?
        float open;
        if (gate.appearMs > 0L) {
            open = Math.min(1.0F, Math.max(0.0F,
                    (now - gate.appearMs - gate.seed * 1400.0F) / 260.0F));
            if (open <= 0.001F) return;
            alpha *= open * open * (3.0F - 2.0F * open);
        } else {
            open = 1.0F;
        }
        float pop = gate.appearMs > 0L ? 0.35F + 0.65F * open : 1.0F;

        float age = gate.age01(now);
        Vec3 center = gate.center.subtract(camera);
        emitGate(buffer, center, rightAxis, upAxis, gate.radius * pop, gate, age, alpha);
    }

    /**
     * 一扇门 = 前盘 + 后盘 + 一圈侧壁，做成有厚度的短圆筒。
     *
     * <p>部件 id 塞进顶点色的 variant 低位（part + variant*0.1），片元里再拆开：
     * 0=前盘、1=后盘（压暗）、2=侧壁（按圆柱法线打光）。这样不用改顶点格式。
     */
    private static void emitGate(BufferBuilder buffer, Vec3 center, Vec3 rightAxis, Vec3 upAxis,
                                 float radius, Gate gate, float age, float alpha) {
        // 相机插进门墙时（第三人称相机正好停在门墙的深度里），贴脸的门会把整个屏幕糊住，
        // 看起来就是"世界黑了、HUD 还在"。这里让镜头附近的门直接淡到 0：
        // 2 格以内全透明，4.5 格以外全亮 —— 镜头永远待在墙外面。
        double distance = center.length();
        if (distance > 0.001D) {
            alpha *= (float) Math.min(1.0D, Math.max(0.0D, (distance - 2.0D) / 2.5D));
            if (alpha <= 0.002F) return;
        }

        Vec3 normal = rightAxis.cross(upAxis);
        if (normal.lengthSqr() < 1.0E-8D) return;
        normal = normal.normalize();

        Vec3 r = rightAxis.scale(radius);
        Vec3 u = upAxis.scale(radius);
        Vec3 half = normal.scale(radius * THICKNESS * 0.5F);

        Vec3 front = center.add(half);
        Vec3 back = center.subtract(half);

        quad(buffer, front, r, u, gate, age, alpha, 0.0F);
        quad(buffer, back, r.scale(0.98F), u.scale(0.98F), gate, age, alpha, 1.0F);
        side(buffer, front, back, r, u, gate, age, alpha);
    }

    private static void quad(BufferBuilder buffer, Vec3 center, Vec3 r, Vec3 u,
                             Gate gate, float age, float alpha, float part) {
        vertex(buffer, center.subtract(r).subtract(u), -1.0F, -1.0F, gate, age, alpha, part);
        vertex(buffer, center.subtract(r).add(u), -1.0F, 1.0F, gate, age, alpha, part);
        vertex(buffer, center.add(r).add(u), 1.0F, 1.0F, gate, age, alpha, part);
        vertex(buffer, center.add(r).subtract(u), 1.0F, -1.0F, gate, age, alpha, part);
    }

    private static void side(BufferBuilder buffer, Vec3 front, Vec3 back, Vec3 r, Vec3 u,
                             Gate gate, float age, float alpha) {
        for (int i = 0; i < SIDE_SEGMENTS; i++) {
            double a0 = (Math.PI * 2.0D * i) / SIDE_SEGMENTS;
            double a1 = (Math.PI * 2.0D * (i + 1)) / SIDE_SEGMENTS;
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);
            Vec3 d0 = r.scale(c0).add(u.scale(s0));
            Vec3 d1 = r.scale(c1).add(u.scale(s1));
            // uv 给的是圆周方向，片元里当圆柱法线用
            vertex(buffer, front.add(d0), c0, s0, gate, age, alpha, 2.0F);
            vertex(buffer, front.add(d1), c1, s1, gate, age, alpha, 2.0F);
            vertex(buffer, back.add(d1), c1, s1, gate, age, alpha * 0.85F, 2.0F);
            vertex(buffer, back.add(d0), c0, s0, gate, age, alpha * 0.85F, 2.0F);
        }
    }

    private static void vertex(BufferBuilder buffer, Vec3 point, float u, float v,
                               Gate gate, float age, float alpha, float part) {
        buffer.vertex((float) point.x, (float) point.y, (float) point.z)
                .uv(u, v)
                .color(gate.seed, part + gate.variant * 0.1F, age, alpha)
                .endVertex();
    }
}
