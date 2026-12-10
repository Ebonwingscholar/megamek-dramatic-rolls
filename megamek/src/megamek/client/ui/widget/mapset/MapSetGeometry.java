/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 *
 * This file is part of MegaMek.
 *
 * MegaMek is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License (GPL),
 * version 3 or (at your option) any later version.
 *
 * MegaMek is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty
 * of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 *
 * A copy of the GPL should have been included with this project;
 * if not, see <https://www.gnu.org/licenses/>.
 */

package megamek.client.ui.widget.mapset;

import java.awt.Point;
import java.awt.Shape;
import java.awt.geom.Area;

import megamek.client.ui.widget.picmap.PMSimpleLabel;
import megamek.client.ui.widget.picmap.PMSimplePolygonArea;
import megamek.client.ui.widget.picmap.PMValueLabel;

final class MapSetGeometry {
    private MapSetGeometry() {
    }

    static Shape shape(PMSimplePolygonArea[] areas, int index) {
        return index >= 0 && index < areas.length && areas[index] != null ? areas[index].getAreaShape() : null;
    }

    static Shape union(PMSimplePolygonArea[] areas, int... indices) {
        Area combined = new Area();
        for (int index : indices) {
            Shape shape = shape(areas, index);
            if (shape != null) {
                combined.add(new Area(shape));
            }
        }
        return combined.isEmpty() ? null : combined;
    }

    static Point anchor(PMValueLabel[] labels, int index) {
        return index >= 0 && index < labels.length && labels[index] != null
              ? labels[index].getTextBaselineCenter() : null;
    }

    static Point labelAnchor(PMSimpleLabel[] labels, int index) {
        if (index < 0 || index >= labels.length || labels[index] == null) {
            return null;
        }
        var bounds = labels[index].getBounds();
        return new Point((int) Math.round(bounds.getCenterX()), (int) Math.round(bounds.getCenterY()));
    }

    static Point center(Point... points) {
        int x = 0;
        int y = 0;
        int count = 0;
        for (Point point : points) {
            if (point != null) {
                x += point.x;
                y += point.y;
                count++;
            }
        }
        return count == 0 ? null : new Point(x / count, y / count);
    }
}
