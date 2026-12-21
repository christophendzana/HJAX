package hsupertable.view;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;

/**
 * HCursors — curseurs par défaut du composant, un par RÔLE.
 * <p>
 * Le reste du composant ne demande jamais « quel curseur Swing ? » mais « quel
 * curseur pour ce rôle ? » (voir {@code HTable.getRoleCursor}). Changer
 * l'apparence d'un rôle se fait donc ici, ou par tableau avec
 * {@code HTable.setRoleCursor}, sans toucher aux gestionnaires de souris.
 * <p>
 * Seul POINTER est un dessin propre au composant (flèche arrondie à dégradé).
 * Les curseurs de redimensionnement, de dessin et de gomme restent ceux du
 * système : ils doivent être reconnus au premier coup d'œil par l'utilisateur.
 */
public final class HCursors {

    /** Situations dans lesquelles le composant affiche un curseur particulier. */
    public enum Role {
        /** Curseur de repos, dans l'en-tête comme dans le corps du tableau. */
        POINTER,
        /** Sur la bordure d'une colonne : redimensionner sa largeur. */
        RESIZE_COLUMN,
        /** Sur la bordure d'une ligne : redimensionner sa hauteur. */
        RESIZE_ROW,
        /** Mode crayon (subdivision à main levée). */
        DRAW,
        /** Mode gomme. */
        ERASE
    }

    /** Taille logique du dessin ; les variantes HiDPI en sont des multiples. */
    private static final int BASE = 32;

    private static final Map<Role, Cursor> DEFAULTS = new EnumMap<>(Role.class);

    private HCursors() {
    }

    /** Curseur par défaut d'un rôle (créé à la première demande, puis conservé). */
    public static synchronized Cursor getDefault(Role role) {
        return DEFAULTS.computeIfAbsent(role, HCursors::create);
    }

    private static Cursor create(Role role) {
        return switch (role) {
            case POINTER -> createPointer();
            case RESIZE_COLUMN -> Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR);
            case RESIZE_ROW -> Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR);
            case DRAW -> Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR);
            case ERASE -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
        };
    }

    // =========================================================================
    // CURSEUR « POINTER » : flèche arrondie, dessinée en code
    // =========================================================================
    /**
     * Construit le curseur personnalisé. Sur une plateforme qui n'en accepte
     * pas (mode headless, taille non supportée), retombe sur le curseur du
     * système : le composant reste utilisable, seul le dessin change.
     */
    private static Cursor createPointer() {
        try {
            Toolkit toolkit = Toolkit.getDefaultToolkit();
            Dimension best = toolkit.getBestCursorSize(BASE, BASE);
            if (best.width < BASE || best.height < BASE) {
                return Cursor.getDefaultCursor();
            }
            int targetSize = best.width;
            Point hotSpot = findTip(renderPointer(targetSize, false));
            BufferedImage image = renderPointer(targetSize, true);
            return toolkit.createCustomCursor(image, hotSpot, "HTable.pointer");
        } catch (UnsupportedOperationException | IndexOutOfBoundsException e) {
            return Cursor.getDefaultCursor();
        }
    }


    /**
     * Sommets de la flèche dans un repère de 32 x 32, EN SUIVANT LE CONTOUR :
     * pointe, aile droite, creux du dos, aile basse. L'ordre compte : le creux
     * doit se trouver entre les deux ailes, sinon le polygone se croise.
     */
    private static final double[][] ARROW = {
            {3.6, 3.6}, {26.0, 11.8}, {17.2, 17.2}, {11.8, 26.0}
    };

    /** Distance d'arrondi de chaque sommet de ARROW, dans le même ordre. */
    private static final double[] ROUNDING = {7.0, 4.6, 4.0, 4.6};

    /**
     * Dessine le curseur sur px x px. {@code decorated} ajoute l'ombre douce et
     * le liseré blanc qui gardent la flèche lisible sur un fond clair, foncé ou
     * bleu ; sans eux, on obtient la forme seule (sert à repérer la pointe).
     * Visibilité paquet : utilisée aussi pour contrôler le dessin à l'œil.
     */
    static BufferedImage renderPointer(int px, boolean decorated) {
        // Rendu interne à 2x pour un calcul géométrique ultra-précis des courbes
        int hiRes = px * 2;
        BufferedImage hiImg = new BufferedImage(hiRes, hiRes, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = hiImg.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(hiRes / (double) BASE, hiRes / (double) BASE);

            Path2D shape = roundedPolygon(ARROW, ROUNDING);

            if (decorated) {
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }

            g.setPaint(new GradientPaint(3.6f, 0f, new Color(0x45D3FF),
                    26.0f, 0f, new Color(0x1A8FFF)));
            g.fill(shape);
        } finally {
            g.dispose();
        }

        // Réduction propre à la taille cible (px x px)
        BufferedImage image = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gOut = image.createGraphics();
        try {
            gOut.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            gOut.drawImage(hiImg, 0, 0, px, px, null);
        } finally {
            gOut.dispose();
        }

        if (decorated) {
            cleanCursorEdges(image, 215);
        }
        return image;
    }


    /**
     * Nettoie les bords du curseur : supprime les pixels trop transparents et
     * supprime la teinte grise/noire causée par l'anticrénelage sur fond vide.
     */
    private static void cleanCursorEdges(BufferedImage img, int threshold) {
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha < threshold) {
                    img.setRGB(x, y, 0x00000000);
                } else if (alpha < 255) {
                    img.setRGB(x, y, 0xFFFFFFFF);
                }
            }
        }
    }

    /** Pixel opaque le plus proche du coin haut-gauche : la pointe de la flèche. */
    private static Point findTip(BufferedImage shapeOnly) {
        Point tip = new Point(0, 0);
        int best = Integer.MAX_VALUE;
        for (int y = 0; y < shapeOnly.getHeight(); y++) {
            for (int x = 0; x < shapeOnly.getWidth(); x++) {
                int alpha = shapeOnly.getRGB(x, y) >>> 24;
                if (alpha >= 128 && x + y < best) {
                    best = x + y;
                    tip = new Point(x, y);
                }
            }
        }
        return tip;
    }

    /**
     * Polygone dont chaque sommet est arrondi : on s'arrête à une distance
     * {@code rounding[i]} avant le sommet, puis on le contourne par une courbe
     * de Bézier dont il est le point de contrôle. Vaut aussi bien pour un
     * sommet saillant (pointe, ailes) que rentrant (creux).
     */
    private static Path2D roundedPolygon(double[][] points, double[] rounding) {
        int n = points.length;
        Path2D.Double path = new Path2D.Double();
        for (int i = 0; i < n; i++) {
            double[] p = points[i];
            double[] before = along(p, points[(i + n - 1) % n], rounding[i]);
            double[] after = along(p, points[(i + 1) % n], rounding[i]);
            if (i == 0) {
                path.moveTo(before[0], before[1]);
            } else {
                path.lineTo(before[0], before[1]);
            }
            path.quadTo(p[0], p[1], after[0], after[1]);
        }
        path.closePath();
        return path;
    }

    /** Point situé à {@code distance} de {@code from} sur le segment vers {@code to}. */
    private static double[] along(double[] from, double[] to, double distance) {
        double dx = to[0] - from[0];
        double dy = to[1] - from[1];
        double length = Math.hypot(dx, dy);
        double t = Math.min(distance, length / 2) / length;
        return new double[]{from[0] + dx * t, from[1] + dy * t};
    }
}