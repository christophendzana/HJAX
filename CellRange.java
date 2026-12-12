package hsupertable.model.selection;

public class CellRange {

    public final int rowStart, colStart, rowEnd, colEnd;

    public CellRange(int r1, int c1, int r2, int c2) {
        this.rowStart = Math.min(r1, r2);
        this.colStart = Math.min(c1, c2);
        this.rowEnd = Math.max(r1, r2);
        this.colEnd = Math.max(c1, c2);
    }

    public boolean isSingleCell() {
        return rowStart == rowEnd && colStart == colEnd;
    }

    public boolean contains(int r, int c) {
        return r >= rowStart && r <= rowEnd
                && c >= colStart && c <= colEnd;
    }

    public int rowCount() {
        return rowEnd - rowStart + 1;
    }

    public int colCount() {
        return colEnd - colStart + 1;
    }

    @Override
    public String toString() {
        return "CellRange[(" + rowStart + "," + colStart + ")→("
                + rowEnd + "," + colEnd + ")]";
    }
}
