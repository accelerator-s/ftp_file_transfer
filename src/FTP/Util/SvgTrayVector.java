package FTP.Util;

import java.awt.*;
import java.awt.geom.*;

/**
 * 与 resources/icons/*.svg 几何路径完全一致的纯 Java2D 矢量绘制器，
 * 保证任意 DPI 缩放倍率（1x / 1.5x / 2x / 3x / 4x）下托盘图标均保持无损锐利。
 */
final class SvgTrayVector {
    private static final Color OUTLINE = new Color(0x424242);
    private static final Color BLUE = new Color(0x2488FF);
    private static final Color LIGHT_BLUE = new Color(0x5CB6FF);
    private static final Color SHADOW_BLUE = new Color(0x00, 0x5C, 0xFF, 0x66); // opacity 0.4
    private static final Color SHADOW_BLUE_SOFT = new Color(0x00, 0x5C, 0xFF, 0x38); // opacity 0.22
    private static final Color SHADOW_BLUE_MID = new Color(0x00, 0x5C, 0xFF, 0x52); // opacity 0.32
    private static final Color RED_BADGE = new Color(0xEA421B);
    private static final Color GREEN_BADGE = new Color(0x1FA957);

    private static final double VIEW_OFFSET = 28.0;
    private static final double VIEW_SIZE = 1080.0;

    private SvgTrayVector() {}

    static void paintServerPlain(Graphics2D g, double targetSize) {
        Graphics2D g2 = (Graphics2D) g.create();
        prepare(g2, targetSize);

        // 与 static/icons/server.svg 一致的居中无角标服务器矢量图形
        Path2D topFill = new Path2D.Double();
        topFill.moveTo(72, 348);
        topFill.lineTo(126, 91);
        topFill.quadTo(140, 31, 203, 31);
        topFill.lineTo(815, 31);
        topFill.quadTo(878, 31, 894, 91);
        topFill.lineTo(948, 348);
        topFill.closePath();
        g2.setColor(Color.WHITE);
        g2.fill(topFill);

        Path2D midFill = new Path2D.Double();
        midFill.moveTo(76, 755);
        midFill.lineTo(127, 528);
        midFill.quadTo(140, 477, 203, 477);
        midFill.lineTo(815, 477);
        midFill.quadTo(878, 477, 893, 528);
        midFill.lineTo(945, 755);
        midFill.closePath();
        g2.fill(midFill);

        g2.fill(new RoundRectangle2D.Double(45, 721, 934, 272, 272, 272));

        // 中间半透明蓝色阴影条
        g2.setColor(SHADOW_BLUE);
        g2.fill(new Rectangle2D.Double(97.75, 586.47, 816.10, 62.06));

        // 底层右侧三个蓝点
        g2.setColor(BLUE);
        fillCircle(g2, 575.61, 850.23, 40.34, 37.24);
        fillCircle(g2, 696.63, 850.23, 40.34, 37.24);
        fillCircle(g2, 814.55, 850.23, 40.34, 37.24);

        // 中间蓝色侧边连接支架
        Path2D bracket = new Path2D.Double();
        bracket.moveTo(913.84, 766.45);
        bracket.lineTo(864.19, 536.82);
        bracket.curveTo(861.09, 521.31, 839.37, 505.79, 817.65, 505.79);
        bracket.lineTo(203.25, 505.79);
        bracket.curveTo(178.42, 505.79, 159.81, 518.21, 156.70, 536.82);
        bracket.lineTo(107.05, 766.45);
        bracket.lineTo(44.99, 754.04);
        bracket.lineTo(94.64, 524.41);
        bracket.curveTo(103.95, 477.87, 150.50, 446.84, 203.25, 446.84);
        bracket.lineTo(814.55, 446.84);
        bracket.curveTo(867.30, 446.84, 913.84, 480.97, 923.15, 524.41);
        bracket.lineTo(972.80, 754.04);
        bracket.closePath();
        g2.fill(bracket);

        // 底层深灰圆角描边
        float stroke = outlineStroke(targetSize);
        g2.setColor(OUTLINE);
        g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new RoundRectangle2D.Double(44.99, 722.0, 934.0, 270.0, 268, 268));

        // 底层左侧浅蓝横条
        g2.setColor(LIGHT_BLUE);
        g2.fill(new RoundRectangle2D.Double(203.25, 822.30, 214.11, 62.06, 62.06, 62.06));

        // 顶层梯形深灰描边
        Path2D topStroke = new Path2D.Double();
        topStroke.moveTo(72.0, 348.0);
        topStroke.lineTo(126.0, 91.0);
        topStroke.curveTo(135.0, 52.0, 162.0, 31.0, 203.25, 31.0);
        topStroke.lineTo(814.55, 31.0);
        topStroke.curveTo(856.0, 31.0, 884.0, 52.0, 894.0, 91.0);
        topStroke.lineTo(948.0, 348.0);
        topStroke.closePath();
        g2.setColor(OUTLINE);
        g2.draw(topStroke);

        // 中层白色胶囊与深灰描边
        RoundRectangle2D.Double midCapsule = new RoundRectangle2D.Double(44.99, 306.0, 934.0, 270.0, 268, 268);
        g2.setColor(Color.WHITE);
        g2.fill(midCapsule);
        g2.setColor(OUTLINE);
        g2.draw(midCapsule);

        // 中层右侧三个蓝点
        g2.setColor(BLUE);
        fillCircle(g2, 575.61, 446.84, 40.34, 37.24);
        fillCircle(g2, 690.42, 446.84, 40.34, 37.24);
        fillCircle(g2, 802.13, 446.84, 40.34, 40.34);

        g2.dispose();
    }

    static void paintServer(Graphics2D g, double targetSize, boolean running) {
        Graphics2D g2 = (Graphics2D) g.create();
        prepare(g2, targetSize);

        // 白色实心内部填充（顶层梯形、中间连接区、底层胶囊）
        Path2D topFill = new Path2D.Double();
        topFill.moveTo(64, 332);
        topFill.lineTo(112, 88);
        topFill.quadTo(122, 29, 185, 29);
        topFill.lineTo(771, 29);
        topFill.quadTo(832, 29, 846, 88);
        topFill.lineTo(895, 332);
        topFill.closePath();
        g2.setColor(Color.WHITE);
        g2.fill(topFill);

        Path2D midFill = new Path2D.Double();
        midFill.moveTo(62, 720);
        midFill.lineTo(112, 510);
        midFill.quadTo(124, 460, 185, 460);
        midFill.lineTo(771, 460);
        midFill.quadTo(832, 460, 845, 510);
        midFill.lineTo(896, 720);
        midFill.closePath();
        g2.fill(midFill);

        g2.fill(new RoundRectangle2D.Double(34, 693, 891, 260, 254, 254));

        // 中间半透明蓝色阴影条
        g2.setColor(SHADOW_BLUE);
        g2.fill(new Rectangle2D.Double(83.93, 561.05, 781.80, 58.25));

        // 底层右侧三个蓝点
        g2.setColor(BLUE);
        fillCircle(g2, 543.81, 824.72, 36.79);
        fillCircle(g2, 657.25, 824.72, 36.79);
        fillCircle(g2, 770.68, 824.72, 36.79);

        // 中间蓝色侧边连接支架
        Path2D bracket = new Path2D.Double();
        bracket.moveTo(865.72, 738.87);
        bracket.lineTo(816.67, 521.20);
        bracket.curveTo(813.60, 505.87, 792.14, 493.60, 770.68, 493.60);
        bracket.lineTo(185.10, 493.60);
        bracket.curveTo(163.64, 493.60, 142.18, 505.87, 139.11, 521.20);
        bracket.lineTo(90.06, 741.94);
        bracket.lineTo(34.87, 726.61);
        bracket.lineTo(83.93, 505.87);
        bracket.curveTo(93.13, 462.95, 136.05, 429.22, 188.17, 429.22);
        bracket.lineTo(773.75, 429.22);
        bracket.curveTo(822.80, 429.22, 868.79, 459.88, 877.99, 505.87);
        bracket.lineTo(927.04, 726.61);
        bracket.closePath();
        g2.fill(bracket);

        // 底层深灰圆角描边
        g2.setColor(OUTLINE);
        g2.setStroke(new BasicStroke(outlineStroke(targetSize), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new RoundRectangle2D.Double(33.2, 692.2, 892.4, 258.8, 258, 258));

        // 底层左侧浅蓝横条
        g2.setColor(LIGHT_BLUE);
        g2.fill(new RoundRectangle2D.Double(185.10, 791.0, 208.48, 61.31, 61.31, 61.31));

        // 顶层梯形深灰描边
        Path2D topStroke = new Path2D.Double();
        topStroke.moveTo(64.0, 332.6);
        topStroke.lineTo(113.0, 87.4);
        topStroke.curveTo(119.1, 54.0, 148.0, 29.1, 185.1, 29.1);
        topStroke.lineTo(770.7, 29.1);
        topStroke.curveTo(808.0, 29.1, 838.0, 54.0, 845.8, 87.4);
        topStroke.lineTo(894.8, 332.6);
        topStroke.closePath();
        g2.setColor(OUTLINE);
        g2.draw(topStroke);

        // 中层白色胶囊与深灰描边
        RoundRectangle2D.Double midCapsule = new RoundRectangle2D.Double(33.2, 294.3, 892.4, 257.6, 257.6, 257.6);
        g2.setColor(Color.WHITE);
        g2.fill(midCapsule);
        g2.setColor(OUTLINE);
        g2.draw(midCapsule);

        // 中层右侧三个蓝点
        g2.setColor(BLUE);
        fillCircle(g2, 543.81, 429.22, 36.79);
        fillCircle(g2, 651.11, 429.22, 36.79);
        fillCircle(g2, 758.42, 426.16, 36.79);

        // 右下角状态徽章（白色外环 + 绿色运行 / 红色停止）
        double bx = 746.16, by = 748.07, br = 245.27;
        g2.setColor(Color.WHITE);
        fillCircle(g2, bx, by, br + 30.66);
        g2.setColor(running ? GREEN_BADGE : RED_BADGE);
        fillCircle(g2, bx, by, br);

        g2.setColor(Color.WHITE);
        if (running) {
            Path2D play = new Path2D.Double();
            play.moveTo(684, 636);
            play.lineTo(868, 748);
            play.lineTo(684, 860);
            play.closePath();
            g2.setStroke(new BasicStroke(targetSize <= 20 ? 58f : 46f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.fill(play);
            g2.draw(play);
        } else {
            double h = targetSize <= 20 ? 78.0 : 61.32;
            g2.fill(new RoundRectangle2D.Double(620.46, 748.07 - h / 2.0, 245.27, h, h, h));
        }

        g2.dispose();
    }

    static void paintClient(Graphics2D g, double targetSize) {
        Graphics2D g2 = (Graphics2D) g.create();
        prepare(g2, targetSize);

        // 底座白色填充与浅蓝阴影
        g2.setColor(Color.WHITE);
        g2.fill(new Rectangle2D.Double(275, 705, 380, 190));
        g2.setColor(SHADOW_BLUE_SOFT);
        g2.fill(new Rectangle2D.Double(275, 705, 380, 190));
        g2.setColor(OUTLINE);
        float stroke = outlineStroke(targetSize);
        g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Double(180, 870, 710, 870));
        g2.draw(new Line2D.Double(350, 708, 350, 868));
        g2.draw(new Line2D.Double(580, 708, 580, 868));

        // 显示器白色机身
        RoundRectangle2D.Double screen = new RoundRectangle2D.Double(52, 88, 844, 624, 184, 184);
        g2.setColor(Color.WHITE);
        g2.fill(screen);

        // 底部装饰条（与服务器中间阴影条同色系）
        g2.setColor(SHADOW_BLUE_MID);
        g2.fill(new RoundRectangle2D.Double(82, 556, 784, 126, 68, 68));

        // 屏幕内简洁文件/FTP UI 元素
        g2.setColor(LIGHT_BLUE);
        g2.fill(new RoundRectangle2D.Double(168, 218, 236, 186, 56, 56));
        Path2D tab = new Path2D.Double();
        tab.moveTo(168, 258);
        tab.lineTo(274, 258);
        tab.lineTo(302, 218);
        tab.lineTo(196, 218);
        tab.quadTo(168, 218, 168, 246);
        tab.closePath();
        g2.setColor(BLUE);
        g2.fill(tab);

        g2.setColor(BLUE);
        g2.fill(new RoundRectangle2D.Double(470, 242, 290, 54, 54, 54));
        g2.setColor(LIGHT_BLUE);
        g2.fill(new RoundRectangle2D.Double(470, 338, 210, 54, 54, 54));

        // 底部电源指示点
        g2.setColor(BLUE);
        fillCircle(g2, 386, 618, 32);
        fillCircle(g2, 484, 618, 32);

        // 显示器主体深灰圆角描边
        g2.setColor(OUTLINE);
        g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(screen);

        // 右下角蓝色传输徽章（与服务器同尺寸同位置同白边）
        double bx = 746.16, by = 748.07, br = 245.27;
        g2.setColor(Color.WHITE);
        fillCircle(g2, bx, by, br + 30.66);
        g2.setColor(BLUE);
        fillCircle(g2, bx, by, br);

        // 白色双向传输箭头（上传 / 下载）
        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(targetSize <= 20 ? 68f : 54f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D up = new Path2D.Double();
        up.moveTo(674, 844);
        up.lineTo(674, 658);
        up.moveTo(614, 718);
        up.lineTo(674, 652);
        up.lineTo(734, 718);
        g2.draw(up);

        Path2D down = new Path2D.Double();
        down.moveTo(818, 652);
        down.lineTo(818, 838);
        down.moveTo(758, 778);
        down.lineTo(818, 844);
        down.lineTo(878, 778);
        g2.draw(down);

        g2.dispose();
    }

    private static float outlineStroke(double targetSize) {
        return targetSize <= 20 ? 74f : 58f;
    }

    private static void prepare(Graphics2D g2, double targetSize) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double scale = targetSize / VIEW_SIZE;
        g2.scale(scale, scale);
        g2.translate(VIEW_OFFSET, VIEW_OFFSET);
    }

    private static void fillCircle(Graphics2D g2, double cx, double cy, double r) {
        g2.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
    }

    private static void fillCircle(Graphics2D g2, double cx, double cy, double rx, double ry) {
        g2.fill(new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2));
    }
}
