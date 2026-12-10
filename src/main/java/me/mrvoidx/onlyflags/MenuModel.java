package me.mrvoidx.onlyflags;

import java.util.ArrayList;
import java.util.List;

final class MenuModel {

    record Row(int rank, String code, String name, int count, double percent) {
    }

    private MenuModel() {
    }

    static int total(List<Stats.Entry> entries) {
        int total = 0;
        for (Stats.Entry entry : entries) {
            total += entry.count();
        }
        return total;
    }

    static List<Row> rows(List<Stats.Entry> entries, int limit) {
        int total = total(entries);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, entries.size()); i++) {
            Stats.Entry entry = entries.get(i);
            rows.add(new Row(i + 1, entry.code(), Countries.name(entry.code()), entry.count(),
                    total == 0 ? 0 : 100.0 * entry.count() / total));
        }
        return rows;
    }
}
