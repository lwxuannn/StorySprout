package storysprout;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;
import javax.imageio.ImageIO;

/** Parses, validates, and renders the submitted finger path. */
final class Drawing {
    static final int SIZE = 512;
    static final int MAX_POINTS = 6000;
    private final Point[] points = new Point[MAX_POINTS];
    private int count;
    private final String path;

    /** Converts submitted rows into points and rejects invalid coordinates. */
    Drawing(String path) {
        if (path.isBlank()) throw new InvalidDrawingException("Draw something first.");
        if (path.length() > 100000) throw new InvalidDrawingException("This drawing is too large.");
        this.path = path.strip();
        for (String row : this.path.split("\\R", MAX_POINTS + 1)) {
            String[] fields = row.split(",", -1);
            if (fields.length != 3 || count == MAX_POINTS || !fields[2].matches("[01]"))
                throw new InvalidDrawingException("Invalid drawing points.");
            int x;
            int y;
            try {
                x = Integer.parseInt(fields[0]);
                y = Integer.parseInt(fields[1]);
            } catch (NumberFormatException ex) {
                throw new InvalidDrawingException("Drawing coordinates must be whole numbers.", ex);
            }
            if (x < 0 || y < 0 || x >= SIZE || y >= SIZE)
                throw new InvalidDrawingException("A point is outside the drawing area.");
            points[count++] = new Point(x, y, fields[2].equals("1"));
        }
    }

    String path() { return path; }

    /** Renders only ink into a PNG for the vision model. */
    String imageData() throws IOException {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = image.createGraphics();
        try {
            pen.setColor(Color.WHITE);
            pen.fillRect(0, 0, SIZE, SIZE);
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setColor(new Color(92, 57, 192));
            pen.setStroke(new BasicStroke(7, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < count; i++) {
                Point point = points[i];
                if (i == 0 || point.start()) pen.fillOval(point.x() - 3, point.y() - 3, 7, 7);
                else pen.drawLine(points[i - 1].x(), points[i - 1].y(), point.x(), point.y());
            }
        } finally {
            pen.dispose();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    /** Supplies a repeatable outline for the classroom demo. */
    static Drawing sample() {
        return new Drawing("256,65,1\n305,173,0\n425,190,0\n338,275,0\n359,398,0\n256,340,0\n153,398,0\n174,275,0\n87,190,0\n207,173,0\n256,65,0");
    }
}
