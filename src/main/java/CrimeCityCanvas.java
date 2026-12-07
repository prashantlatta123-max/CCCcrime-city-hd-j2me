import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.game.GameCanvas;
import java.util.Random;

public class CrimeCityCanvas extends GameCanvas implements Runnable {
    private CrimeCityMIDlet midlet;
    private volatile boolean running = false;
    private boolean paused = false;
    private Random rand = new Random();

    // City Map (16x16 tiles, each 64x64 pixels)
    private static final int MAP_W = 16;
    private static final int MAP_H = 16;
    private static final int TILE = 64;
    // 0 = Road, 1 = Building, 2 = Park/Grass
    private int[][] map = new int[MAP_H][MAP_W];
    private int[][] bldColor = new int[MAP_H][MAP_W];

    // Smooth Camera
    private double camX, camY;

    // Player stats
    private double px = 160, py = 160;
    private double pAngle = 0;
    private int health = 100;
    private int cash = 500;
    private int wanted = 0;
    private int inCarIndex = -1; // -1 means on foot
    private int shootCooldown = 0;
    private int frameCount = 0;

    // Cars (Traffic + Sports + Police)
    private static final int MAX_CARS = 14;
    private double[] carX = new double[MAX_CARS];
    private double[] carY = new double[MAX_CARS];
    private double[] carSpeed = new double[MAX_CARS];
    private double[] carAngle = new double[MAX_CARS];
    private int[] carColor = new int[MAX_CARS];
    private boolean[] isPolice = new boolean[MAX_CARS];

    // NPCs
    private static final int MAX_NPCS = 18;
    private double[] npcX = new double[MAX_NPCS];
    private double[] npcY = new double[MAX_NPCS];
    private double[] npcVx = new double[MAX_NPCS];
    private double[] npcVy = new double[MAX_NPCS];
    private boolean[] npcAlive = new boolean[MAX_NPCS];

    // Bullets
    private static final int MAX_BULLETS = 20;
    private double[] bulX = new double[MAX_BULLETS];
    private double[] bulY = new double[MAX_BULLETS];
    private double[] bulVx = new double[MAX_BULLETS];
    private double[] bulVy = new double[MAX_BULLETS];
    private int[] bulLife = new int[MAX_BULLETS];

    private Font hudFont = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_SMALL);

    public CrimeCityCanvas(CrimeCityMIDlet midlet) {
        super(false);
        this.midlet = midlet;
        setFullScreenMode(true);
        initCity();
    }

    private void initCity() {
        int[] palette = {0x5A6577, 0x7A5C58, 0x4E6E6B, 0x8A795D, 0x615975};
        for (int r = 0; r < MAP_H; r++) {
            for (int c = 0; c < MAP_W; c++) {
                // Grid roads every 3rd tile
                if (r == 0 || c == 0 || r == MAP_H - 1 || c == MAP_W - 1) {
                    map[r][c] = 1;
                    bldColor[r][c] = 0x3A3F47;
                } else if (r % 3 == 1 || c % 3 == 1) {
                    map[r][c] = 0; // Road
                } else if ((r == 5 && c == 5) || (r == 11 && c == 11)) {
                    map[r][c] = 2; // Park
                } else {
                    map[r][c] = 1; // Building
                    bldColor[r][c] = palette[Math.abs(rand.nextInt()) % palette.length];
                }
            }
        }

        px = 1 * TILE + 32;
        py = 1 * TILE + 32;
        health = 100;
        wanted = 0;
        inCarIndex = -1;

        int[] carColors = {0xD92B2B, 0xE6B800, 0x2680EB, 0x2ECC71, 0xE67E22, 0xFFFFFF};
        for (int i = 0; i < MAX_CARS; i++) {
            int gridR = (1 + (Math.abs(rand.nextInt()) % 4) * 3);
            int gridC = (1 + (Math.abs(rand.nextInt()) % 4) * 3);
            carX[i] = gridC * TILE + 32;
            carY[i] = gridR * TILE + 32;
            carAngle[i] = (Math.abs(rand.nextInt()) % 4) * 90;
            carSpeed[i] = 1.6;
            isPolice[i] = (i < 4);
            carColor[i] = isPolice[i] ? 0x1A1A2E : carColors[i % carColors.length];
        }

        for (int i = 0; i < MAX_NPCS; i++) {
            spawnNpc(i);
        }
    }

    private void spawnNpc(int i) {
        int r = 1 + (Math.abs(rand.nextInt()) % 4) * 3;
        int c = 1 + (Math.abs(rand.nextInt()) % 4) * 3;
        npcX[i] = c * TILE + 12 + Math.abs(rand.nextInt() % 40);
        npcY[i] = r * TILE + 12 + Math.abs(rand.nextInt() % 40);
        double ang = (Math.abs(rand.nextInt()) % 360) * 3.14159 / 180.0;
        npcVx[i] = Math.cos(ang) * 0.8;
        npcVy[i] = Math.sin(ang) * 0.8;
        npcAlive[i] = true;
    }

    public void start() {
        running = true;
        new Thread(this).start();
    }

    public void stop() {
        running = false;
    }

    public void setPaused(boolean p) {
        paused = p;
    }

    protected void keyPressed(int keyCode) {
        if (health <= 0) {
            if (keyCode == KEY_STAR || keyCode == KEY_NUM5 || getGameAction(keyCode) == FIRE) {
                initCity();
            }
            return;
        }
        int action = getGameAction(keyCode);
        // Key 5 or Center FIRE = Enter/Exit Car
        if (keyCode == KEY_NUM5 || action == FIRE) {
            toggleCar();
        }
        // Key 0, # or GAME_A = Shoot
        if (keyCode == KEY_NUM0 || keyCode == KEY_POUND || action == GAME_A) {
            fireBullet();
        }
    }

    private void toggleCar() {
        if (inCarIndex != -1) {
            // Exit car safely
            carSpeed[inCarIndex] = 0;
            px = carX[inCarIndex] + 22;
            py = carY[inCarIndex];
            if (isWall(px, py)) {
                px = carX[inCarIndex] - 22;
            }
            inCarIndex = -1;
        } else {
            // Find nearest car
            int best = -1;
            double bestDist = 45.0;
            for (int i = 0; i < MAX_CARS; i++) {
                double dx = carX[i] - px;
                double dy = carY[i] - py;
                double d = Math.sqrt(dx * dx + dy * dy);
                if (d < bestDist) {
                    bestDist = d;
                    best = i;
                }
            }
            if (best != -1) {
                inCarIndex = best;
                if (isPolice[best] && wanted < 2) wanted = 2;
            }
        }
    }

    private void fireBullet() {
        if (shootCooldown > 0) return;
        for (int i = 0; i < MAX_BULLETS; i++) {
            if (bulLife[i] <= 0) {
                double ang = (inCarIndex != -1 ? carAngle[inCarIndex] : pAngle) * 3.14159 / 180.0;
                bulX[i] = px;
                bulY[i] = py;
                bulVx[i] = Math.cos(ang) * 9.0;
                bulVy[i] = Math.sin(ang) * 9.0;
                bulLife[i] = 35;
                shootCooldown = 8;
                break;
            }
        }
    }

    public void run() {
        Graphics g = getGraphics();
        while (running) {
            long start = System.currentTimeMillis();
            if (!paused) {
                update();
                render(g);
                flushGraphics();
            }
            long elapsed = System.currentTimeMillis() - start;
            long sleep = 16 - elapsed; // ~60 FPS target
            if (sleep < 2) sleep = 2;
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException e) {}
        }
    }

    private void update() {
        frameCount++;
        if (shootCooldown > 0) shootCooldown--;
        if (health <= 0) return;

        int keys = getKeyStates();
        boolean up = (keys & UP_PRESSED) != 0;
        boolean down = (keys & DOWN_PRESSED) != 0;
        boolean left = (keys & LEFT_PRESSED) != 0;
        boolean right = (keys & RIGHT_PRESSED) != 0;

        if (inCarIndex != -1) {
            // Smooth Driving Physics
            if (up) carSpeed[inCarIndex] += 0.22;
            else if (down) carSpeed[inCarIndex] -= 0.20;
            else carSpeed[inCarIndex] *= 0.94;

            if (carSpeed[inCarIndex] > 6.5) carSpeed[inCarIndex] = 6.5;
            if (carSpeed[inCarIndex] < -2.5) carSpeed[inCarIndex] = -2.5;

            if (Math.abs(carSpeed[inCarIndex]) > 0.3) {
                double turn = (carSpeed[inCarIndex] > 0) ? 4.5 : -4.5;
                if (left) carAngle[inCarIndex] -= turn;
                if (right) carAngle[inCarIndex] += turn;
            }

            double rad = carAngle[inCarIndex] * 3.14159 / 180.0;
            double nx = carX[inCarIndex] + Math.cos(rad) * carSpeed[inCarIndex];
            double ny = carY[inCarIndex] + Math.sin(rad) * carSpeed[inCarIndex];

            if (!isWall(nx, carY[inCarIndex])) carX[inCarIndex] = nx;
            else carSpeed[inCarIndex] *= -0.3;

            if (!isWall(carX[inCarIndex], ny)) carY[inCarIndex] = ny;
            else carSpeed[inCarIndex] *= -0.3;

            px = carX[inCarIndex];
            py = carY[inCarIndex];
        } else {
            // Smooth Walking
            double dx = 0, dy = 0;
            if (up) dy -= 2.4;
            if (down) dy += 2.4;
            if (left) dx -= 2.4;
            if (right) dx += 2.4;

            if (dx != 0 || dy != 0) {
                if (dx > 0 && dy == 0) pAngle = 0;
                else if (dx < 0 && dy == 0) pAngle = 180;
                else if (dy > 0 && dx == 0) pAngle = 90;
                else if (dy < 0 && dx == 0) pAngle = 270;
                else if (dx > 0 && dy > 0) pAngle = 45;
                else if (dx < 0 && dy > 0) pAngle = 135;
                else if (dx < 0 && dy < 0) pAngle = 225;
                else pAngle = 315;

                if (!isWall(px + dx, py)) px += dx;
                if (!isWall(px, py + dy)) py += dy;
            }
        }

        // Update AI Cars & Police Chase
        for (int i = 0; i < MAX_CARS; i++) {
            if (i == inCarIndex) continue;
            if (isPolice[i] && wanted > 0) {
                // Chase player
                double dx = px - carX[i];
                double dy = py - carY[i];
                double dist = Math.sqrt(dx * dx + dy * dy);
                if (dist > 15) {
                    double spd = 1.8 + wanted * 0.45;
                    double nx = carX[i] + (dx / dist) * spd;
                    double ny = carY[i] + (dy / dist) * spd;
                    if (!isWall(nx, carY[i])) carX[i] = nx;
                    if (!isWall(carX[i], ny)) carY[i] = ny;
                    if (Math.abs(dx) > Math.abs(dy)) carAngle[i] = (dx > 0) ? 0 : 180;
                    else carAngle[i] = (dy > 0) ? 90 : 270;
                } else if (frameCount % 25 == 0) {
                    health -= (inCarIndex != -1 ? 4 : 8);
                }
            } else {
                // Normal Traffic AI
                double rad = carAngle[i] * 3.14159 / 180.0;
                double nx = carX[i] + Math.cos(rad) * carSpeed[i];
                double ny = carY[i] + Math.sin(rad) * carSpeed[i];
                if (isWall(nx, ny)) {
                    carAngle[i] = (carAngle[i] + 90) % 360;
                } else {
                    carX[i] = nx;
                    carY[i] = ny;
                }
            }
        }

        // Update NPCs
        for (int i = 0; i < MAX_NPCS; i++) {
            if (!npcAlive[i]) {
                if (frameCount % 120 == 0) spawnNpc(i);
                continue;
            }
            if (!isWall(npcX[i] + npcVx[i], npcY[i] + npcVy[i])) {
                npcX[i] += npcVx[i];
                npcY[i] += npcVy[i];
            } else {
                npcVx[i] = -npcVx[i];
                npcVy[i] = -npcVy[i];
            }
            // Hit by player car
            if (inCarIndex != -1 && Math.abs(carSpeed[inCarIndex]) > 2.0) {
                if (Math.abs(npcX[i] - px) < 16 && Math.abs(npcY[i] - py) < 16) {
                    npcAlive[i] = false;
                    cash += 50;
                    if (wanted < 5) wanted++;
                }
            }
        }

        // Update Bullets
        for (int i = 0; i < MAX_BULLETS; i++) {
            if (bulLife[i] <= 0) continue;
            bulX[i] += bulVx[i];
            bulY[i] += bulVy[i];
            bulLife[i]--;
            if (isWall(bulX[i], bulY[i])) {
                bulLife[i] = 0;
                continue;
            }
            for (int n = 0; n < MAX_NPCS; n++) {
                if (npcAlive[n] && Math.abs(bulX[i] - npcX[n]) < 12 && Math.abs(bulY[i] - npcY[n]) < 12) {
                    npcAlive[n] = false;
                    bulLife[i] = 0;
                    cash += 75;
                    if (wanted < 5) wanted++;
                    break;
                }
            }
        }

        // Smooth Camera Interpolation
        double targetX = px - getWidth() / 2.0;
        double targetY = py - getHeight() / 2.0;
        camX += (targetX - camX) * 0.18;
        camY += (targetY - camY) * 0.18;
    }

    private boolean isWall(double x, double y) {
        int c = (int) (x / TILE);
        int r = (int) (y / TILE);
        if (r < 0 || c < 0 || r >= MAP_H || c >= MAP_W) return true;
        return map[r][c] == 1;
    }

    private void render(Graphics g) {
        int w = getWidth();
        int h = getHeight();
        int cx = (int) camX;
        int cy = (int) camY;

        // Background asphalt
        g.setColor(0x2B2D30);
        g.fillRect(0, 0, w, h);

        // Draw City Tiles
        int startC = Math.max(0, cx / TILE - 1);
        int endC = Math.min(MAP_W - 1, (cx + w) / TILE + 1);
        int startR = Math.max(0, cy / TILE - 1);
        int endR = Math.min(MAP_H - 1, (cy + h) / TILE + 1);

        for (int r = startR; r <= endR; r++) {
            for (int c = startC; c <= endC; c++) {
                int sx = c * TILE - cx;
                int sy = r * TILE - cy;
                if (map[r][c] == 0) {
                    // Road with dashed lines
                    g.setColor(0x34373B);
                    g.fillRect(sx, sy, TILE, TILE);
                    g.setColor(0xD4AF37);
                    g.fillRect(sx + TILE / 2 - 1, sy + 8, 2, 16);
                    g.fillRect(sx + TILE / 2 - 1, sy + 40, 2, 16);
                    g.fillRect(sx + 8, sy + TILE / 2 - 1, 16, 2);
                    g.fillRect(sx + 40, sy + TILE / 2 - 1, 16, 2);
                } else if (map[r][c] == 2) {
                    // Park
                    g.setColor(0x2E7D32);
                    g.fillRect(sx, sy, TILE, TILE);
                    g.setColor(0x43A047);
                    g.fillArc(sx + 10, sy + 10, 22, 22, 0, 360);
                    g.fillArc(sx + 34, sy + 32, 20, 20, 0, 360);
                } else {
                    // 2.5D Enhanced Building with Shadow & Roof
                    g.setColor(0x181A1C); // Drop shadow
                    g.fillRect(sx + 6, sy + 6, TILE, TILE);
                    g.setColor(0x23272E); // Sidewalk border
                    g.fillRect(sx, sy, TILE, TILE);
                    g.setColor(bldColor[r][c]); // Main roof
                    g.fillRect(sx + 4, sy + 4, TILE - 10, TILE - 10);
                    g.setColor(0x90A4AE); // Roof inner ledge
                    g.drawRect(sx + 8, sy + 8, TILE - 18, TILE - 18);
                    g.setColor(0x455A64); // AC unit detail
                    g.fillRect(sx + 14, sy + 14, 12, 10);
                }
            }
        }

        // Draw NPCs
        for (int i = 0; i < MAX_NPCS; i++) {
            if (!npcAlive[i]) continue;
            int sx = (int) npcX[i] - cx;
            int sy = (int) npcY[i] - cy;
            g.setColor(0x111111);
            g.fillArc(sx - 5, sy - 3, 10, 10, 0, 360);
            g.setColor(0xFFCC99);
            g.fillArc(sx - 4, sy - 4, 8, 8, 0, 360);
        }

        // Draw Cars
        for (int i = 0; i < MAX_CARS; i++) {
            int sx = (int) carX[i] - cx;
            int sy = (int) carY[i] - cy;
            boolean horiz = (Math.abs(Math.cos(carAngle[i] * 3.14159 / 180.0)) > 0.7);
            int cw = horiz ? 30 : 18;
            int ch = horiz ? 18 : 30;

            // Shadow
            g.setColor(0x111111);
            g.fillRoundRect(sx - cw / 2 + 3, sy - ch / 2 + 3, cw, ch, 6, 6);
            // Car Body
            g.setColor(carColor[i]);
            g.fillRoundRect(sx - cw / 2, sy - ch / 2, cw, ch, 6, 6);
            // Windshield / Roof
            g.setColor(0x81D4FA);
            g.fillRect(sx - cw / 2 + 4, sy - ch / 2 + 4, cw - 8, ch - 8);
            // Police Flashing Lights
            if (isPolice[i]) {
                g.setColor((frameCount / 6) % 2 == 0 ? 0xFF1744 : 0x2979FF);
                g.fillRect(sx - 3, sy - 3, 6, 6);
            }
        }

        // Draw Player (if on foot)
        if (inCarIndex == -1) {
            int sx = (int) px - cx;
            int sy = (int) py - cy;
            g.setColor(0x000000);
            g.fillArc(sx - 6, sy - 6, 12, 12, 0, 360);
            g.setColor(0x00E676); // Jacket
            g.fillArc(sx - 5, sy - 5, 10, 10, 0, 360);
            g.setColor(0xFFE0B2); // Head
            g.fillArc(sx - 3, sy - 3, 6, 6, 0, 360);
        }

        // Draw Bullets
        g.setColor(0xFFEB3B);
        for (int i = 0; i < MAX_BULLETS; i++) {
            if (bulLife[i] > 0) {
                g.fillRect((int) bulX[i] - cx - 2, (int) bulY[i] - cy - 2, 4, 4);
            }
        }

        // Draw HUD Bar
        g.setColor(0x121212);
        g.fillRect(0, 0, w, 26);
        g.setFont(hudFont);
        // Health Bar
        g.setColor(0xB71C1C);
        g.fillRect(6, 7, 50, 10);
        g.setColor(0x00E676);
        g.fillRect(6, 7, Math.max(0, health / 2), 10);
        // Cash
        g.setColor(0xFFD54F);
        g.drawString("$" + cash, 64, 5, Graphics.TOP | Graphics.LEFT);
        // Wanted Stars
        StringBuffer stars = new StringBuffer();
        for (int s = 0; s < wanted; s++) stars.append("*");
        g.setColor(0xFF5252);
        g.drawString(stars.toString(), w - 6, 5, Graphics.TOP | Graphics.RIGHT);

        // Live Minimap (Bottom Right)
        int mmSize = 48;
        int mx = w - mmSize - 6;
        int my = h - mmSize - 6;
        g.setColor(0x000000);
        g.fillRect(mx - 2, my - 2, mmSize + 4, mmSize + 4);
        g.setColor(0x263238);
        g.fillRect(mx, my, mmSize, mmSize);
        // Player dot on minimap
        int pMx = mx + (int) (px * mmSize / (MAP_W * TILE));
        int pMy = my + (int) (py * mmSize / (MAP_H * TILE));
        g.setColor(0x00E676);
        g.fillRect(pMx - 1, pMy - 1, 3, 3);
        // Police dots
        for (int i = 0; i < MAX_CARS; i++) {
            if (isPolice[i]) {
                int cMx = mx + (int) (carX[i] * mmSize / (MAP_W * TILE));
                int cMy = my + (int) (carY[i] * mmSize / (MAP_H * TILE));
                g.setColor(0xFF1744);
                g.fillRect(cMx, cMy, 2, 2);
            }
        }

        // Wasted Screen
        if (health <= 0) {
            g.setColor(0x000000);
            g.fillRect(20, h / 2 - 25, w - 40, 50);
            g.setColor(0xFF1744);
            g.drawString("WASTED! Press 5 to Restart", w / 2, h / 2 - 8, Graphics.TOP | Graphics.HCENTER);
        }
    }
}
