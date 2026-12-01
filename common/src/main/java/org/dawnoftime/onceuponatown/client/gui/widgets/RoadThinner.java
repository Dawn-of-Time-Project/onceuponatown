package org.dawnoftime.onceuponatown.client.gui.widgets;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the map roads twice as thin as their footprint, since the map is drawn at twice the road width scale.
 * Works on a grid of half blocks, over all roads at once so that the joints between pieces stay connected.
 */
final class RoadThinner {

    /**
     * One road piece: its footprint ('1' = road) and its origin in map blocks.
     * runs receives the thinned road as {x, z, length} rows, in half blocks.
     */
    record Road(List<String> footprint, int minX, int minZ, List<int[]> runs) {}

    // Neighbours of a cell, clockwise from the one above
    private static final int[][] AROUND = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};

    private RoadThinner() {}

    static void thin(List<Road> roads) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Road road : roads) {
            for (int fz = 0; fz < road.footprint().size(); fz++) {
                minX = Math.min(minX, road.minX() * 2);
                minZ = Math.min(minZ, road.minZ() * 2);
                maxX = Math.max(maxX, (road.minX() + road.footprint().get(fz).length()) * 2);
                maxZ = Math.max(maxZ, (road.minZ() + fz + 1) * 2);
            }
        }
        if (minX > maxX) return;
        // One empty cell all around, so neighbours can be read without bound checks
        int originX = minX - 1;
        int originZ = minZ - 1;
        int width = maxX - minX + 2;
        int height = maxZ - minZ + 2;

        // Road index + 1 of each cell, 0 when empty
        int[][] owner = new int[height][width];
        for (int i = 0; i < roads.size(); i++) {
            Road road = roads.get(i);
            for (int fz = 0; fz < road.footprint().size(); fz++) {
                String row = road.footprint().get(fz);
                for (int fx = 0; fx < row.length(); fx++) {
                    if (row.charAt(fx) != '1') continue;
                    int x = (road.minX() + fx) * 2 - originX;
                    int z = (road.minZ() + fz) * 2 - originZ;
                    for (int dz = 0; dz < 2; dz++) {
                        for (int dx = 0; dx < 2; dx++) owner[z + dz][x + dx] = i + 1;
                    }
                }
            }
        }

        boolean[][] line = centerLine(owner, width, height);
        for (int z = 1; z < height - 1; z++) {
            int start = 0;
            int current = 0;
            for (int x = 1; x < width; x++) {
                // The center line is widened to two cells, which is one block
                boolean kept = line[z][x] || line[z][x - 1] || line[z - 1][x] || line[z - 1][x - 1];
                int here = kept ? owner[z][x] : 0;
                if (here == current) continue;
                if (current != 0) {
                    roads.get(current - 1).runs().add(new int[]{ start + originX, z + originZ, x - start });
                }
                start = x;
                current = here;
            }
        }
    }

    // Zhang-Suen thinning: peels the road borders until a one cell wide connected line remains
    private static boolean[][] centerLine(int[][] owner, int width, int height) {
        boolean[][] cells = new boolean[height][width];
        for (int z = 0; z < height; z++) {
            for (int x = 0; x < width; x++) cells[z][x] = owner[z][x] != 0;
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int step = 0; step < 2; step++) {
                List<int[]> removed = new ArrayList<>();
                for (int z = 1; z < height - 1; z++) {
                    for (int x = 1; x < width - 1; x++) {
                        if (cells[z][x] && isRemovable(cells, x, z, step)) removed.add(new int[]{ x, z });
                    }
                }
                for (int[] cell : removed) cells[cell[1]][cell[0]] = false;
                changed |= !removed.isEmpty();
            }
        }
        return cells;
    }

    private static boolean isRemovable(boolean[][] cells, int x, int z, int step) {
        boolean[] n = new boolean[8];
        for (int i = 0; i < 8; i++) n[i] = cells[z + AROUND[i][1]][x + AROUND[i][0]];
        int count = 0;
        int transitions = 0;
        for (int i = 0; i < 8; i++) {
            if (n[i]) count++;
            if (!n[i] && n[(i + 1) % 8]) transitions++;
        }
        if (count < 2 || count > 6 || transitions != 1) return false;
        boolean up = n[0], right = n[2], down = n[4], left = n[6];
        return step == 0
            ? !(up && right && down) && !(right && down && left)
            : !(up && right && left) && !(up && down && left);
    }
}
