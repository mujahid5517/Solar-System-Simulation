
import java.applet.Applet;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.net.URL;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;

/**
 * SolarSystemApplet - Java Applet version
 * A solar system simulation with zoom, pan, play/pause, speed control,
 * trails toggle/clear, auto-fit, center-on-sun, and distance measurement.
 */
public class SolarSystem extends Applet implements Runnable, ActionListener, MouseListener,
        MouseMotionListener, MouseWheelListener {

    private static final int FPS = 25;
    private static final int TIMER_MS = 1000 / FPS;
    private static final int TRAIL_MAX = 1000;
    private static final double MIN_SCALE = 1e-11;
    private static final double MAX_SCALE = 1e-2;
    private static final double ZOOM_FACTOR = 1.12;

    private final List<Body> bodies = new ArrayList<>();
    private Thread animationThread;
    private double scale = 1e-6;
    private double centerX, centerY;
    private double simDays = 0.0;
    private double daysPerSecond = 5.0;
    private boolean running = true;
    private boolean showTrails = true;
    private Point lastDrag = null;
    private Body selectedA = null, selectedB = null;
    private final DecimalFormat kmFormat = new DecimalFormat("#,###");

    private Image offscreenImage;
    private Graphics offscreenGraphics;
    private Image backgroundImage; // Declare the background image variable

    // UI Controls
    private Button playPauseBtn;
    private Scrollbar speedSlider;
    private Checkbox trailsCheck;
    private Button clearTrailsBtn;
    private Button autoFitBtn;
    private Button centerSunBtn;
    private Button resetBtn;
    private Label infoLabel;

    @Override
    public void init() {
        setLayout(new BorderLayout());
        setBackground(Color.BLACK); // This will be covered by the image

        // Load background image
        try {
            URL bgUrl = new URL(getCodeBase(), "galaxy_background.gif"); // Assuming the galaxy image is named "galaxy_background.gif"
            backgroundImage = Toolkit.getDefaultToolkit().getImage(bgUrl);
            MediaTracker tracker = new MediaTracker(this);
            tracker.addImage(backgroundImage, 0);
            tracker.waitForAll();
            if (backgroundImage.getWidth(null) > 0) {
                System.out.println("Loaded background image successfully.");
            } else {
                System.err.println("Failed to load background image.");
                backgroundImage = null; // Don't use if failed to load
            }
        } catch (Exception e) {
            System.err.println("Error loading background image: " + e.getMessage());
            backgroundImage = null;
        }


        // Load planet images and set up bodies
        initBodies();

        // Create control panel
        Panel controlPanel = new Panel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        controlPanel.setBackground(new Color(40, 40, 40));

        playPauseBtn = new Button("Pause");
        playPauseBtn.addActionListener(this);
        controlPanel.add(playPauseBtn);

        controlPanel.add(new Label("Speed (days/sec):"));
        speedSlider = new Scrollbar(Scrollbar.HORIZONTAL, (int)daysPerSecond, 1, 0, 2001);
        speedSlider.setPreferredSize(new Dimension(200, 20));
        speedSlider.addAdjustmentListener(e -> daysPerSecond = speedSlider.getValue());
        controlPanel.add(speedSlider);

        trailsCheck = new Checkbox("Show Trails", showTrails);
        trailsCheck.addItemListener(e -> {
            showTrails = trailsCheck.getState();
            if (!showTrails) clearTrails();
        });
        controlPanel.add(trailsCheck);

        clearTrailsBtn = new Button("Clear Trails");
        clearTrailsBtn.addActionListener(this);
        controlPanel.add(clearTrailsBtn);

        autoFitBtn = new Button("Auto-Fit View");
        autoFitBtn.addActionListener(this);
        controlPanel.add(autoFitBtn);

        centerSunBtn = new Button("Center on Sun");
        centerSunBtn.addActionListener(this);
        controlPanel.add(centerSunBtn);

        resetBtn = new Button("Reset");
        resetBtn.addActionListener(this);
        controlPanel.add(resetBtn);

        infoLabel = new Label("Click two planets to measure distance.");
        infoLabel.setForeground(Color.WHITE);
        controlPanel.add(infoLabel);

        add(controlPanel, BorderLayout.SOUTH);

        addMouseListener(this);
        addMouseMotionListener(this);
        addMouseWheelListener(this);
    }

    @Override
    public void start() {
        if (animationThread == null) {
            animationThread = new Thread(this);
            animationThread.start();
        }
        autoFit();
    }

    @Override
    public void stop() {
        running = false;
        animationThread = null;
    }

    @Override
    public void run() {
        Thread currentThread = Thread.currentThread();
        while (animationThread == currentThread && running) {
            simDays += daysPerSecond * (TIMER_MS / 1000.0);
            updateBodiesPositionsAndTrails();
            repaint();
            try {
                Thread.sleep(TIMER_MS);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private void initBodies() {
        bodies.clear();

        // Add all 9 bodies (Sun + 8 planets)
        bodies.add(new Body("Sun",       0,             30,     0,     new Color(255, 204, 51), true,  "sun.gif"));
        bodies.add(new Body("Mercury",   57_909_227,    18,     88,    new Color(169, 169, 169), false, "mercury.gif"));
        bodies.add(new Body("Venus",     108_209_475,   24,     225,   new Color(218, 165, 32),  false, "venus.gif"));
        bodies.add(new Body("Earth",     149_598_262,   26,     365,   new Color(75, 119, 190),  false, "earth.gif"));
        bodies.add(new Body("Mars",      227_943_824,   22,     687,   new Color(188, 39, 50),   false, "mars.gif"));

        // MODIFIED DISTANCES for Jupiter, Saturn, Uranus, Neptune
        bodies.add(new Body("Jupiter",   350_000_000L,  26,     4333,  new Color(210, 180, 140), false, "jupiter.gif"));
        bodies.add(new Body("Saturn",    450_000_000L,  46,    10759,  new Color(222, 184, 135), false, "saturn.gif"));
        bodies.add(new Body("Uranus",    600_000_000L,  26,    30687,  new Color(173, 216, 230), false, "uranus.gif"));
        bodies.add(new Body("Neptune",   750_000_000L,  34,    60190,  new Color(72, 92, 185),   false, "neptune.png"));

        Random rnd = new Random(42);
        for (Body b : bodies) {
            b.phase = rnd.nextDouble() * Math.PI * 2;
            loadPlanetImage(b);
        }
    }

    private void loadPlanetImage(Body b) {
        if (b.imageName != null) {
            try {
                // Change file extension to .gif (you can also keep the same name if already .gif)
                String gifName = b.imageName.replace(".png", ".gif");
                URL url = new URL(getCodeBase(), gifName);
                b.image = Toolkit.getDefaultToolkit().createImage(url);

                // Ensure the GIF is fully loaded
                MediaTracker tracker = new MediaTracker(this);
                tracker.addImage(b.image, 0);
                tracker.waitForAll();

                if (b.image.getWidth(null) <= 0) {
                    System.err.println("GIF loading failed for " + b.name + " (" + gifName + "). Check file name and placement.");
                    b.image = null;
                } else {
                    System.out.println("Loaded animated GIF for " + b.name + " from " + gifName);
                }

            } catch (Exception e) {
                System.err.println("Error loading GIF for " + b.name + ": " + e.getMessage());
                b.image = null;
            }
        }
    }



    private void updateBodiesPositionsAndTrails() {
        for (Body b : bodies) {
            double x = centerX, y = centerY;
            if (!b.isSun) {
                double angle = b.orbitalPeriodDays > 0
                        ? ((simDays % b.orbitalPeriodDays) / b.orbitalPeriodDays) * 2 * Math.PI + b.phase
                        : b.phase;
                double rpx = b.distanceKm * scale;
                x = centerX + rpx * Math.cos(angle);
                y = centerY + rpx * Math.sin(angle);
            }
            b.screenX = x;
            b.screenY = y;
            if (showTrails) {
                b.trail.addLast(new Point2D.Double(x, y));
                if (b.trail.size() > TRAIL_MAX) b.trail.removeFirst();
            }
        }
    }

    @Override
    public void update(Graphics g) {
        paint(g);
    }

    @Override
    public void paint(Graphics g0) {
        int w = getWidth();
        int h = getHeight();

        if (offscreenImage == null) {
            offscreenImage = createImage(w, h);
            offscreenGraphics = offscreenImage.getGraphics();
        }

        Graphics2D g = (Graphics2D) offscreenGraphics;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // --- Draw the background image FIRST ---
        if (backgroundImage != null) { // Draw the background image scaled to exactly fill the applet area
            g.drawImage(backgroundImage, 0, 0, getWidth(), getHeight(), this); }
        else {
            // Fallback gradient if image not found
            GradientPaint gp = new GradientPaint(0, 0, Color.BLACK, 0, getHeight(), new Color(10, 10, 20));
            g.setPaint(gp);
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        // ---------------------------------------

        // Draw orbits
        g.setStroke(new BasicStroke(3f));
        g.setColor(new Color(255, 255, 255, 90));
        for (Body b : bodies) {
            if (b.isSun) continue;
            double r = b.distanceKm * scale;
            double d = r * 2;
            if (d < 1e7 && d > 0.5) {
                g.draw(new Ellipse2D.Double(centerX - r, centerY - r, d, d));
            }
        }

        // Draw trails
        if (showTrails) {
            g.setStroke(new BasicStroke(1.25f));
            for (Body b : bodies) {
                if (b.trail.size() < 2) continue;
                Path2D path = new Path2D.Double();
                Iterator<Point2D> it = b.trail.iterator();
                Point2D p = it.next();
                path.moveTo(p.getX(), p.getY());
                while (it.hasNext()) {
                    p = it.next();
                    path.lineTo(p.getX(), p.getY());
                }
                g.setColor(new Color(b.color.getRed(), b.color.getGreen(), b.color.getBlue(), 120));
                g.draw(path);
            }
        }

        // Draw planets
        for (Body b : bodies) {
            double x = b.screenX, y = b.screenY, r = b.drawRadius;

            // Draw planet image if available, otherwise draw colored circle
            if (b.image != null && b.image.getWidth(null) > 0) {
                int size = (int)(r * 2);
                g.drawImage(b.image, (int)(x - r), (int)(y - r), size, size, null);
            } else {
                g.setColor(b.color);
                g.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
                g.setColor(Color.BLACK);
                g.setStroke(new BasicStroke(1.5f));
                g.draw(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
            }

            // Highlight selected planets
            if (b == selectedA || b == selectedB) {
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2.5f));
                double outer = r + 6;
                g.draw(new Ellipse2D.Double(x - outer, y - outer, outer * 2, outer * 2));
            }


// Draw label
            g.setColor(Color.WHITE);
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.drawString(b.name, (float)(x + r + 4), (float)y);
        }

        // Draw info overlay
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        g.setColor(new Color(0, 0, 0, 140));
        int infoHeight = selectedA != null && selectedB != null ? 135 : 115;
        g.fillRoundRect(8, 8, 320, infoHeight, 8, 8);
        g.setColor(Color.WHITE);
        int infoX = 16, infoY = 28;
        g.drawString(String.format("Simulation days: %.1f", simDays), infoX, infoY);
        infoY += 18;
        g.drawString(String.format("Speed: %.1f days/sec", daysPerSecond), infoX, infoY);
        infoY += 18;
        g.drawString(String.format("Scale: %.3g px/km", scale), infoX, infoY);
        infoY += 18;

        if (selectedA != null) g.drawString("Selected A: " + selectedA.name, infoX, infoY += 18);
        if (selectedB != null) g.drawString("Selected B: " + selectedB.name, infoX, infoY += 18);
        if (selectedA != null && selectedB != null) {
            double dx = selectedA.screenX - selectedB.screenX;
            double dy = selectedA.screenY - selectedB.screenY;
            double px = Math.sqrt(dx * dx + dy * dy);
            double km = px / scale;
            g.drawString(String.format("Distance: %s km (%.1f px)", kmFormat.format((long)km), px), infoX, infoY += 18);
        }

        g0.drawImage(offscreenImage, 0, 0, null);
    }

    private void autoFit() {
        int w = Math.max(100, getWidth());
        int h = Math.max(100, getHeight());
        double maxDist = bodies.stream()
                .filter(b -> !b.isSun)
                .mapToDouble(b -> b.distanceKm)
                .max()
                .orElse(1e6);
        scale = Math.min(w, h) * 0.45 / maxDist;
        scale = clamp(scale, MIN_SCALE, MAX_SCALE);
        centerX = w / 2.0;
        centerY = h / 2.0;
        clearTrails();
        repaint();
    }

    private void centerOnSun() {
        centerX = getWidth() / 2.0;
        centerY = getHeight() / 2.0;
        repaint();
    }

    private void clearTrails() {
        bodies.forEach(b -> b.trail.clear());
        repaint();
    }

    private void resetSimulation() {
        simDays = 0;
        daysPerSecond = 5.0;
        showTrails = true;
        speedSlider.setValue((int)daysPerSecond);
        trailsCheck.setState(true);
        initBodies();
        autoFit();
    }

    private Body findBodyAtPoint(Point p) {
        return bodies.stream()
                .filter(b -> Math.hypot(p.x - b.screenX, p.y - b.screenY) <= b.drawRadius + 6)
                .findFirst()
                .orElse(null);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == playPauseBtn) {
            running = !running;
            playPauseBtn.setLabel(running ? "Pause" : "Play");
            if (running) start();
        } else if (source == clearTrailsBtn) {
            clearTrails();
        } else if (source == autoFitBtn) {
            autoFit();
        } else if (source == centerSunBtn) {
            centerOnSun();
        } else if (source == resetBtn) {
            resetSimulation();
        }
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        if (e.getButton() == MouseEvent.BUTTON3) {
            selectedA = selectedB = null;
        } else {
            Body clicked = findBodyAtPoint(e.getPoint());
            if (clicked != null) {
                if (selectedA == null) {
                    selectedA = clicked;
                } else if (selectedB == null) {
                    selectedB = clicked == selectedA ? null : clicked;
                } else {
                    selectedA = clicked;
                    selectedB = null;
                }
            } else {
                selectedA = selectedB = null;
            }
        }
        repaint();
    }

    @Override
    public void mousePressed(MouseEvent e) {
        lastDrag = e.getPoint();
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        lastDrag = null;
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        if (lastDrag != null) {
            Point cur = e.getPoint();
            centerX += cur.x - lastDrag.x;
            centerY += cur.y - lastDrag.y;
            lastDrag = cur;
            repaint();
        }
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
        double factor = Math.pow(ZOOM_FACTOR, -e.getWheelRotation());
        double mouseX = e.getX(), mouseY = e.getY();
        double worldX = (mouseX - centerX) / scale;
        double worldY = (mouseY - centerY) / scale;

        scale = clamp(scale * factor, MIN_SCALE, MAX_SCALE);
        centerX = mouseX - worldX * scale;
        centerY = mouseY - worldY * scale;
        repaint();
    }

    @Override public void mouseEntered(MouseEvent e) {}
    @Override public void mouseExited(MouseEvent e) {}
    @Override public void mouseMoved(MouseEvent e) {}

    static class Body {
        final String name;
        final double distanceKm;
        final double drawRadius;
        final double orbitalPeriodDays;
        final Color color;
        final boolean isSun;
        final String imageName;
        Image image;
        double screenX, screenY;
        double phase;
        final Deque<Point2D> trail = new ArrayDeque<>();

        Body(String name, double distanceKm, double drawRadius, double orbitalPeriodDays,
             Color color, boolean isSun, String imageName) {
            this.name = name;
            this.distanceKm = distanceKm;
            this.drawRadius = drawRadius;
            this.orbitalPeriodDays = orbitalPeriodDays;
            this.color = color;
            this.isSun = isSun;
            this.imageName = imageName;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}