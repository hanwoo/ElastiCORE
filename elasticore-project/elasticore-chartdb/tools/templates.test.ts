import { describe, it, expect } from 'vitest';
import { mkdirSync, writeFileSync } from 'fs';
import { templates } from '@/templates-data/templates-data';
import { diagramToJSONOutput } from '@/lib/export-import-utils';

// CHARTDB_OUT=dir: every template diagram ChartDB ships, written as its "Export Diagram" writes one.
describe('templates', () => {
    it('are exported', () => {
        const out = process.env.CHARTDB_OUT!;
        mkdirSync(out, { recursive: true });
        for (const t of templates) {
            writeFileSync(`${out}/${t.slug}.json`, diagramToJSONOutput(t.diagram));
        }
        console.log(`[ok] ${templates.length} templates`);
        expect(templates.length).toBeGreaterThan(0);
    });
});
