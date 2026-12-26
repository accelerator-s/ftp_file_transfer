package FTP.Util;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** 以 32 个逻辑像素为基准绘制，随桌面缩放。 */
public enum ShellIcon {
    FOLDER, NEW_FOLDER, FILE, IMAGE, ARCHIVE, TEXT, PDF, WORD, EXCEL, POWERPOINT, MARKDOWN, CODE, SERVER, SERVER_LEGACY, COMPUTER, SITE, NETWORK,
    USER, USERS, ADD_USER, SETTINGS, LOG, LOCK, UPLOAD, DOWNLOAD, DELETE, RENAME, COPY, CUT, PASTE,
    BACK, FORWARD, UP, NEXT, REFRESH, FIND, START, STOP, PIN, MINIMIZE_TRAY, CHECK, CLOSE, LIST, PROPERTIES,
    TRAY_CLIENT, TRAY_SERVER, TRAY_SERVER_STOPPED;

    public ImageIcon icon(int size) {
        int s = Math.max(1, size);
        // 备用位图按屏幕缩放倍率生成，确保禁用态等 Swing 自动派生图标在 HiDPI 下依然清晰。
        int bakeScale = defaultScale();
        BufferedImage img = iconImage(s * bakeScale);
        return new ImageIcon(img) {
            @Override
            public int getIconWidth() {
                return s;
            }
            @Override
            public int getIconHeight() {
                return s;
            }
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g2 = (Graphics2D) graphics.create();
                g2.translate(x, y);
                paintVector(g2, s);
                g2.dispose();
            }
        };
    }

    public BufferedImage iconImage(int pixelSize) {
        int s = Math.max(1, pixelSize);
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        paintVector(g, s);
        g.dispose();
        return img;
    }

    private void paintVector(Graphics2D g2, double targetSize) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        if (this == SERVER) {
            SvgTrayVector.paintServerPlain(g2, targetSize);
        } else if (this == TRAY_SERVER) {
            SvgTrayVector.paintServer(g2, targetSize, true);
        } else if (this == TRAY_SERVER_STOPPED) {
            SvgTrayVector.paintServer(g2, targetSize, false);
        } else if (this == TRAY_CLIENT) {
            SvgTrayVector.paintClient(g2, targetSize);
        } else {
            g2.scale(targetSize / 32d, targetSize / 32d);
            draw(g2);
        }
    }

    private static int defaultScale() {
        try {
            if (GraphicsEnvironment.isHeadless()) return 1;
            GraphicsConfiguration gc = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice().getDefaultConfiguration();
            double s = Math.max(gc.getDefaultTransform().getScaleX(), gc.getDefaultTransform().getScaleY());
            return Math.max(1, Math.min(4, (int) Math.ceil(s)));
        } catch (Exception ignored) {
            return 1;
        }
    }

    private static void line(Graphics2D g, int rgb, float stroke, int... xy) {
        g.setColor(new Color(rgb));
        g.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D p = new Path2D.Float();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        g.draw(p);
    }

    private static void rect(Graphics2D g, int rgb, int x, int y, int w, int h) {
        g.setColor(new Color(rgb));
        g.fillRect(x, y, w, h);
    }

    private static void gradient(Graphics2D g, int top, int bottom, int y, int h) {
        g.setPaint(new GradientPaint(0, y, new Color(top), 0, y + h, new Color(bottom)));
    }

    private static void person(Graphics2D g, int x, int y, int color) {
        gradient(g, color, new Color(color).darker().getRGB(), y + 10, 12);
        g.fillRoundRect(x, y + 10, 18, 12, 10, 9);
        gradient(g, 0xffe0ab, 0xd5915a, y, 13);
        g.fillOval(x + 3, y, 12, 14);
        g.setColor(new Color(0x77533d));
        g.fillArc(x + 3, y, 12, 11, 0, 180);
    }

    private void draw(Graphics2D g) {
        int gray = 0x4d5660, blue = 0x087ccc, green = 0x299747;
        switch (this) {
            case FOLDER:
            case NEW_FOLDER:
                rect(g, 0xedb446, 2, 4, 12, 6);
                rect(g, 0xe5a63e, 2, 7, 27, 21);
                rect(g, 0xfff9d6, 4, 9, 24, 8);
                gradient(g, 0xffe694, 0xffc541, 11, 17);
                g.fillPolygon(new int[] {2, 31, 29, 2}, new int[] {11, 11, 28, 28}, 4);
                if (this == NEW_FOLDER) {
                    line(g, 0xffffff, 6, 24, 16, 24, 28);
                    line(g, 0xffffff, 6, 18, 22, 30, 22);
                    line(g, green, 4, 24, 16, 24, 28);
                    line(g, green, 4, 18, 22, 30, 22);
                }
                break;
            case CUT:
                line(g, gray, 3, 10, 22, 25, 3);
                line(g, gray, 3, 22, 22, 7, 3);
                g.setColor(new Color(blue));
                g.drawOval(3, 20, 9, 9);
                g.drawOval(20, 20, 9, 9);
                break;
            case PASTE:
                rect(g, 0xc88a32, 4, 4, 23, 26);
                rect(g, 0xffdf98, 6, 6, 19, 22);
                rect(g, gray, 10, 1, 11, 7);
                rect(g, blue, 12, 12, 18, 19);
                rect(g, 0xffffff, 14, 14, 14, 15);
                line(g, blue, 2, 17, 19, 25, 19);
                line(g, blue, 2, 17, 24, 23, 24);
                break;
            case COPY:
                rect(g, 0x5697c5, 2, 2, 18, 23);
                rect(g, 0xe3f5ff, 3, 3, 16, 21);
                g.translate(6, 5);
                g.scale(.88, .88);
                TEXT.draw(g);
                break;
            case FILE:
            case TEXT:
            case PDF:
            case WORD:
            case EXCEL:
            case POWERPOINT:
            case MARKDOWN:
            case CODE:
            case ARCHIVE:
            case IMAGE:
            case LOG:
            case PROPERTIES:
                rect(g, 0x859aab, 5, 2, 22, 28);
                gradient(g, 0xffffff, 0xe8f4fe, 4, 24);
                g.fillRect(6, 3, 20, 26);
                rect(g, 0xb5d3ea, 20, 3, 6, 6);
                if (this == IMAGE) {
                    rect(g, 0x74c9fa, 7, 10, 18, 15);
                    g.setColor(new Color(0x429b4c));
                    g.fillPolygon(new int[] {7, 13, 18, 22, 25, 25, 7}, new int[] {20, 14, 20, 17, 20, 25, 25}, 7);
                } else if (this == ARCHIVE) {
                    for (int i = 0; i < 7; i++) rect(g, gray, 12 + 3 * (i % 2), 3 + i * 3, 4, 3);
                    rect(g, 0xe6a629, 12, 23, 7, 5);
                } else if (this == PDF) {
                    rect(g, 0xd73928, 3, 12, 26, 13);
                    g.setColor(Color.WHITE);
                    g.setFont(new Font("SansSerif", Font.BOLD, 10));
                    g.drawString("PDF", 5, 22);
                } else if (this == WORD) {
                    for (int y = 9; y <= 23; y += 4) rect(g, 0x9ec0e6, 13, y, 11, 2);
                    rect(g, 0x1b5ebe, 2, 10, 16, 16);
                    g.setColor(Color.WHITE);
                    g.setFont(new Font("SansSerif", Font.BOLD, 12));
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString("W", 2 + (16 - fm.stringWidth("W")) / 2, 22);
                } else if (this == EXCEL) {
                    for (int y = 9; y <= 21; y += 4) {
                        rect(g, 0x8bc3a3, 14, y, 4, 2);
                        rect(g, 0x8bc3a3, 20, y, 4, 2);
                    }
                    rect(g, 0x1d6f42, 2, 10, 16, 16);
                    g.setColor(Color.WHITE);
                    g.setFont(new Font("SansSerif", Font.BOLD, 12));
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString("X", 2 + (16 - fm.stringWidth("X")) / 2, 22);
                } else if (this == POWERPOINT) {
                    g.setColor(new Color(0xf09b82));
                    g.fillArc(15, 11, 9, 9, 90, 270);
                    rect(g, 0xe87b5b, 14, 22, 10, 2);
                    rect(g, 0xc43e1c, 2, 10, 16, 16);
                    g.setColor(Color.WHITE);
                    g.setFont(new Font("SansSerif", Font.BOLD, 12));
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString("P", 2 + (16 - fm.stringWidth("P")) / 2, 22);
                } else if (this == MARKDOWN) {
                    rect(g, 0x2f4356, 3, 12, 26, 13);
                    g.setColor(Color.WHITE);
                    g.setFont(new Font("SansSerif", Font.BOLD, 10));
                    FontMetrics fm = g.getFontMetrics();
                    g.drawString("MD", 3 + (26 - fm.stringWidth("MD")) / 2, 22);
                } else if (this == CODE) {
                    line(g, 0x0078d4, 2.2f, 13, 13, 9, 17, 13, 21);
                    line(g, 0x0078d4, 2.2f, 19, 13, 23, 17, 19, 21);
                    line(g, 0x5c9cd8, 1.8f, 17, 12, 15, 22);
                } else if (this == PROPERTIES) {
                    line(g, 0xce4930, 3, 10, 16, 14, 20, 22, 11);
                } else if (this != FILE) {
                    for (int y = 10; y <= 24; y += 4) rect(g, 0x6892b1, 9, y, 14, 2);
                    if (this == LOG) rect(g, blue, 8, 5, 10, 3);
                }
                break;
            case COMPUTER:
            case NETWORK:
                rect(g, 0x697983, 13, 22, 6, 5);
                rect(g, 0x889ba9, 8, 27, 16, 2);
                rect(g, 0x354c5b, 1, 4, 30, 20);
                gradient(g, 0x79d4ff, 0x0072cd, 5, 17);
                g.fillRect(3, 6, 26, 16);
                if (this == NETWORK) {
                    g.translate(14, 14);
                    g.scale(.56, .56);
                    SITE.draw(g);
                }
                break;
            case SERVER_LEGACY:
                gradient(g, 0xa2b6c4, 0x526476, 1, 29);
                g.fillRoundRect(4, 1, 21, 30, 3, 3);
                for (int y = 5; y <= 22; y += 8) {
                    rect(g, 0x354958, 6, y, 17, 5);
                    rect(g, 0x83eb68, 18, y + 1, 3, 3);
                }
                break;
            case SITE:
                gradient(g, 0x67d1fd, 0x0067b7, 2, 28);
                g.fillOval(1, 1, 30, 30);
                g.setColor(new Color(0xe3fbff));
                g.setStroke(new BasicStroke(1.4f));
                g.drawOval(9, 2, 14, 28);
                g.drawLine(2, 16, 30, 16);
                g.drawLine(16, 2, 16, 30);
                g.drawLine(4, 9, 28, 9);
                g.drawLine(4, 23, 28, 23);
                break;
            case USERS:
            case ADD_USER:
            case USER:
                if (this == USERS) person(g, 13, 2, 0x66bd64);
                person(g, this == USER ? 7 : 1, 6, 0x409de5);
                if (this == ADD_USER) {
                    line(g, green, 4, 24, 8, 24, 20);
                    line(g, green, 4, 18, 14, 30, 14);
                }
                break;
            case SETTINGS:
                g.setColor(new Color(0x65869d));
                for (int i = 0; i < 8; i++) {
                    g.fillRect(13, 1, 6, 7);
                    g.rotate(Math.PI / 4, 16, 16);
                }
                g.fillOval(4, 4, 24, 24);
                g.setColor(Color.WHITE);
                g.fillOval(10, 10, 12, 12);
                break;
            case LOCK:
                g.setColor(new Color(gray));
                g.setStroke(new BasicStroke(4));
                g.drawRoundRect(9, 3, 14, 23, 14, 14);
                gradient(g, 0xffdc6e, 0xe99f23, 12, 17);
                g.fillRoundRect(4, 12, 24, 18, 4, 4);
                line(g, gray, 3, 16, 18, 16, 23);
                break;
            case UPLOAD:
            case DOWNLOAD:
                rect(g, 0x8296a5, 2, 24, 28, 6);
                rect(g, 0xd0e1e6, 3, 24, 26, 3);
                rect(g, 0x55ea47, 24, 27, 4, 2);
                if (this == DOWNLOAD) {
                    g.translate(0, 24);
                    g.scale(1, -1);
                }
                gradient(g, this == UPLOAD ? 0x66bfff : 0x8dda54, this == UPLOAD ? 0x0069be : 0x309333, 1, 20);
                g.fillPolygon(new int[] {16, 29, 21, 21, 11, 11, 3}, new int[] {1, 13, 13, 22, 22, 13, 13}, 7);
                break;
            case DELETE:
            case CLOSE:
                int c = this == DELETE ? 0xd44b41 : gray;
                int w = this == DELETE ? 5 : 2;
                line(g, c, w, 6, 6, 26, 26);
                line(g, c, w, 26, 6, 6, 26);
                break;
            case RENAME:
                rect(g, 0x619ac4, 1, 7, 30, 18);
                rect(g, 0xffffff, 2, 8, 28, 16);
                rect(g, 0x8dceff, 4, 10, 14, 12);
                line(g, gray, 2, 18, 3, 21, 5, 24, 3);
                line(g, gray, 2, 21, 5, 21, 27);
                line(g, gray, 2, 18, 29, 21, 27, 24, 29);
                break;
            case BACK:
            case FORWARD:
            case UP:
                if (this == FORWARD) g.rotate(Math.PI, 16, 16);
                if (this == UP) g.rotate(Math.PI / 2, 16, 16);
                line(g, gray, 2.4f, 15, 5, 4, 16, 15, 27);
                line(g, gray, 2.4f, 5, 16, 29, 16);
                break;
            case NEXT:
                line(g, gray, 3, 11, 6, 21, 16, 11, 26);
                break;
            case REFRESH:
                g.setColor(new Color(blue));
                g.setStroke(new BasicStroke(2.5f));
                g.drawArc(4, 4, 24, 24, 35, 291);
                line(g, blue, 2.5f, 26, 2, 26, 11, 17, 11);
                break;
            case FIND:
                g.setColor(new Color(gray));
                g.setStroke(new BasicStroke(2));
                g.drawOval(4, 3, 17, 17);
                line(g, gray, 3, 19, 19, 28, 28);
                break;
            case CHECK:
                line(g, green, 4, 4, 16, 13, 25, 28, 7);
                break;
            case STOP:
                rect(g, 0xc74637, 6, 6, 20, 20);
                break;
            case START:
                g.setColor(new Color(green));
                g.fillPolygon(new int[] {7, 28, 7}, new int[] {3, 16, 29}, 3);
                break;
            case PIN:
                g.setColor(new Color(blue));
                g.fillPolygon(new int[] {16, 20, 31, 22, 26, 16, 6, 10, 1, 8, 5, 13}, new int[] {1, 11, 11, 18, 30, 23, 30, 18, 11, 11, 11, 11}, 12);
                break;
            case MINIMIZE_TRAY:
                // 简洁的“最小化到系统托盘”图标：托盘底槽 + 向下收起箭头
                rect(g, gray, 4, 5, 24, 3);
                g.setColor(new Color(gray));
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawRoundRect(4, 5, 24, 21, 3, 3);
                line(g, blue, 2.8f, 16, 11, 16, 20);
                line(g, blue, 2.8f, 11, 16, 16, 21, 21, 16);
                rect(g, 0xe8f3fc, 6, 22, 20, 3);
                break;
            case LIST:
                for (int y = 4; y <= 24; y += 7) {
                    rect(g, blue, 2, y, 5, 5);
                    rect(g, gray, 10, y + 1, 20, 2);
                }
                break;
            default:
                break;
        }
    }
}
