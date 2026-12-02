import { describe, it, expect } from 'vitest';
import { readFileSync, writeFileSync } from 'fs';
import {
    diagramFromJSONInput,
    diagramToJSONOutput,
} from '@/lib/export-import-utils';
import { exportBaseSQL } from '@/lib/data/sql-export/export-sql-script';

// CHARTDB_FILES="a.json;b.json": each is read as ChartDB's "Import Diagram" reads it, written again as
// "Export Diagram" writes it (<file>.reexport.json), and exported as SQL (<file>.chartdb.sql).
const files = (process.env.CHARTDB_FILES ?? '').split(';').filter(Boolean);

describe('diagrams written by elasticore-chartdb', () => {
    for (const file of files) {
        it(file, () => {
            const raw = readFileSync(file, 'utf8');
            const given = JSON.parse(raw);
            const diagram = diagramFromJSONInput(raw);
            expect(diagram.tables?.length).toBe(given.tables.length);
            expect(diagram.relationships?.length ?? 0).toBe(
                (given.relationships ?? []).length
            );
            // every relationship and index points at a table and fields that exist
            const tables = new Map((diagram.tables ?? []).map((t) => [t.id, t]));
            for (const r of diagram.relationships ?? []) {
                const s = tables.get(r.sourceTableId);
                const t = tables.get(r.targetTableId);
                expect(s, `source of ${r.name}`).toBeDefined();
                expect(t, `target of ${r.name}`).toBeDefined();
                expect(
                    s!.fields.some((f) => f.id === r.sourceFieldId),
                    `source field of ${r.name}`
                ).toBe(true);
                expect(
                    t!.fields.some((f) => f.id === r.targetFieldId),
                    `target field of ${r.name}`
                ).toBe(true);
            }
            for (const t of diagram.tables ?? []) {
                for (const i of t.indexes ?? []) {
                    for (const id of i.fieldIds) {
                        expect(
                            t.fields.some((f) => f.id === id),
                            `field of index ${i.name} of ${t.name}`
                        ).toBe(true);
                    }
                }
            }
            writeFileSync(
                file.replace(/\.json$/, '.reexport.json'),
                diagramToJSONOutput(diagram)
            );
            const sql = exportBaseSQL({
                diagram,
                targetDatabaseType: diagram.databaseType,
            });
            expect(sql.length).toBeGreaterThan(0);
            writeFileSync(file.replace(/\.json$/, '.chartdb.sql'), sql);
            console.log(
                `[ok] ${file}: ${diagram.tables?.length} tables, ${diagram.relationships?.length ?? 0} relationships, sql ${sql.length} chars`
            );
        });
    }
});
