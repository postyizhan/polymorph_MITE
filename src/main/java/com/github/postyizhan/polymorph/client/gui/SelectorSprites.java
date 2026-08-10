package com.github.postyizhan.polymorph.client.gui;

import net.minecraft.Minecraft;
import net.minecraft.ResourceLocation;
import net.minecraft.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * 选择器控件的贴图常量与绘制原语。贴图取自上游 polymorph_plus 26.1.2，逐字节原样搬运
 * （同为 LGPL-3.0），路径亦保留上游的 {@code textures/gui/sprites/} 以便日后 diff 上游。
 *
 * <p>上游用 {@code WidgetSprites}（现代 MC 的 sprite 系统）按 enabled / enabledFocused 成对
 * 取用；1.6.4 无 sprite 系统，故在此展开成六个显式 {@link ResourceLocation}。
 */
public final class SelectorSprites {
    /** 候选格：未选中。 */
    public static final ResourceLocation OUTPUT = gui("output_button");
    /** 候选格：未选中 + 悬停。 */
    public static final ResourceLocation OUTPUT_HOVER = gui("output_button_highlighted");
    /** 候选格：当前选中。 */
    public static final ResourceLocation CURRENT = gui("current_output");
    /** 候选格：当前选中 + 悬停。 */
    public static final ResourceLocation CURRENT_HOVER = gui("current_output_highlighted");
    /** 展开/收起按钮：常态。 */
    public static final ResourceLocation SELECTOR = gui("selector_button");
    /** 展开/收起按钮：悬停。 */
    public static final ResourceLocation SELECTOR_HOVER = gui("selector_button_highlighted");

    /** 候选格贴图边长，亦即格间距（上游 {@code SelectionWidget.BUTTON_SIZE}）。 */
    public static final int CELL_PX = 25;
    /** 展开/收起按钮贴图边长。 */
    public static final int SELECTOR_PX = 16;

    private SelectorSprites() {
    }

    /**
     * 必须用三参构造器显式传 {@code verify=false}。MITE 给 {@code ResourceLocation} 加了原版
     * 没有的存在性校验：两参构造器内部传 {@code true}，会把自己挂进静态 {@code
     * resources_to_verify}，之后 {@code verifyResourceLocations()} 遍历时若 {@code exists()}
     * 为假就调 {@code Minecraft.setErrorMessage}（已 javap 复验字节码）。这些常量在类初始化时
     * 构造，时机早于资源包就绪，让它进校验队列是自找麻烦 —— 我们不需要这层校验。
     */
    private static ResourceLocation gui(String name) {
        return new ResourceLocation("polymorph", "textures/gui/sprites/" + name + ".png", false);
    }

    /**
     * 整张贴图铺到 (x,y,w,h)。**不用 {@code Gui.drawTexturedModalRect}** —— 它把 UV 除以
     * 硬编码的 256，只对 256×256 图集成立；这里的图是 25×25 与 16×16，用它算出的 UV 全错。
     * 故走 {@link Tessellator} 手写归一化 UV（整图恒为 0..1）。
     *
     * <p>调用方须保证 w/h 等于贴图原始像素尺寸：这些图是 1px 斜面的原版风格按钮，非整数缩放
     * 会把斜面糊掉。
     */
    public static void blit(ResourceLocation texture, int x, int y, int w, int h) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        // 贴图带透明角（sprite 四角 alpha=0），不开混合会画成黑角。
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        // 顶点序与原版一致：左下 → 右下 → 右上 → 左上。z 恒 0，调用方已关深度测试，
        // 层级由绘制顺序决定。
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(x, y + h, 0.0D, 0.0D, 1.0D);
        t.addVertexWithUV(x + w, y + h, 0.0D, 1.0D, 1.0D);
        t.addVertexWithUV(x + w, y, 0.0D, 1.0D, 0.0D);
        t.addVertexWithUV(x, y, 0.0D, 0.0D, 0.0D);
        t.draw();

        GL11.glDisable(GL11.GL_BLEND);
    }
}
