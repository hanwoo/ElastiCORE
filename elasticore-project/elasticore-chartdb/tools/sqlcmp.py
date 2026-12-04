import io
import re
import sys

# Compares the SQL ChartDB exports from a diagram with the DDL the generator committed, fact by fact:
# tables, columns (type, NOT NULL, identity), primary keys, foreign keys, unique and plain indexes.
# Names of constraints are left out: ChartDB writes its own for foreign keys and indexes.
#
#   python sqlcmp.py <schema-{db}.sql> <ChartDB's SQL> [postgresql|h2|oracle|sqlserver]
#
# A DEFAULT is part of a column: the generator's DDL has none, so ChartDB's SQL may have none either.

DB = sys.argv[3] if len(sys.argv) > 3 else 'postgresql'


def norm_type(t):
    t = t.strip().lower()
    t = re.sub(r'\s+', ' ', t)
    t = re.sub(r'\(\s*(\d+)\s*,\s*(\d+)\s*\)', r'(\1,\2)', t)
    t = re.sub(r'\((\d+),0\)', r'(\1)', t)
    identity = False
    if re.search(r' generated (by default|always)( on null)? as identity', t):
        identity = True
        t = re.sub(r' generated (by default|always)( on null)? as identity', '', t)
    if ' identity(1,1)' in t:
        identity = True
        t = t.replace(' identity(1,1)', '')
    if DB != 'postgresql':
        # The other databases' types are the DDL's own words in the diagram: compared as they are written.
        return t + (' identity' if identity else '')
    if t in ('bigserial', 'serial', 'smallserial'):
        identity = True
        t = {'bigserial': 'bigint', 'serial': 'integer', 'smallserial': 'smallint'}[t]
    t = re.sub(r'^timestamp\(\d+\) with time zone$', 'timestamptz', t)
    t = re.sub(r'^timestamp with time zone$', 'timestamptz', t)
    t = re.sub(r'^timestamp\(\d+\)$', 'timestamp', t)
    t = re.sub(r'^time\(\d+\)$', 'time', t)
    t = {'int': 'integer', 'int4': 'integer', 'int8': 'bigint', 'float4': 'real', 'float8': 'double precision',
         'float(53)': 'double precision', 'float(24)': 'real', 'bool': 'boolean', 'decimal': 'numeric',
         'character varying': 'varchar'}.get(t, t)
    t = re.sub(r'^decimal\(', 'numeric(', t)
    t = re.sub(r'^character varying\(', 'varchar(', t)
    return t + (' identity' if identity else '')


def facts(sql):
    out = set()
    sql = re.sub(r'--[^\n]*', '', sql).replace('"', '').replace('[', '').replace(']', '')
    # H2 is told the schema of a table referenced from another schema; it is the default one.
    sql = sql.replace('REFERENCES PUBLIC.', 'REFERENCES ')
    for m in re.finditer(r'CREATE TABLE (?:IF NOT EXISTS )?(\S+) \((.*?)\n\);', sql, re.S | re.I):
        table = m.group(1)
        out.add('table %s' % table)
        for line in m.group(2).split('\n'):
            line = line.strip().rstrip(',')
            if not line:
                continue
            pk = re.match(r'(?:CONSTRAINT \S+ )?PRIMARY KEY\s*\((.*?)\)', line, re.I)
            if pk:
                out.add('key %s (%s)' % (table, ','.join(sorted(re.sub(r'\s+', '', pk.group(1)).split(',')))))
                continue
            uq = re.match(r'(?:CONSTRAINT \S+ )?UNIQUE\s*\((.*?)\)', line, re.I)
            if uq:
                out.add('unique %s (%s)' % (table, re.sub(r'\s+', '', uq.group(1))))
                continue
            fk = re.match(r'(?:CONSTRAINT \S+ )?FOREIGN KEY\s*\((.*?)\) REFERENCES (\S+?)\s*\((.*?)\)', line, re.I)
            if fk:
                out.add('fk %s(%s) -> %s(%s)' % (table, fk.group(1), fk.group(2), fk.group(3)))
                continue
            name, rest = line.split(' ', 1)
            notnull = bool(re.search(r'\bNOT NULL\b', rest, re.I))
            unique = bool(re.search(r'\bUNIQUE\b', rest, re.I))
            if re.search(r'\bPRIMARY KEY\b', rest, re.I):
                out.add('key %s (%s)' % (table, name))
                notnull = True
            rest = re.sub(r'\b(NOT NULL|UNIQUE|PRIMARY KEY)\b', '', rest, flags=re.I)
            default = re.search(r'(?<!BY )\bDEFAULT\b\s*(.*)$', rest, flags=re.I)
            rest = re.sub(r'(?<!BY )\bDEFAULT\b.*$', '', rest, flags=re.I)
            out.add('column %s.%s %s%s' % (table, name, norm_type(rest), ' not null' if notnull else ''))
            if default:
                out.add('default %s.%s %s' % (table, name, default.group(1).strip()))
            if unique:
                out.add('unique %s (%s)' % (table, name))
    for m in re.finditer(r'ALTER TABLE (?:ONLY )?(\S+)\s+ADD CONSTRAINT \S+\s+FOREIGN KEY\s*\((.*?)\)\s*REFERENCES (\S+?)\s*\((.*?)\)', sql, re.I):
        out.add('fk %s(%s) -> %s(%s)' % (m.group(1), re.sub(r'\s+', '', m.group(2)), m.group(3), re.sub(r'\s+', '', m.group(4))))
    for m in re.finditer(r'ALTER TABLE (?:ONLY )?(\S+)\s+ADD CONSTRAINT \S+\s+UNIQUE\s*\((.*?)\)', sql, re.I):
        out.add('unique %s (%s)' % (m.group(1), re.sub(r'\s+', '', m.group(2))))
    for m in re.finditer(r'CREATE (UNIQUE )?INDEX (?:IF NOT EXISTS )?\S+\s+ON (\S+?)\s*(?:USING \w+\s*)?\((.*?)\)(?: WHERE [^;]*)?;', sql, re.I):
        out.add('%s %s (%s)' % ('unique' if m.group(1) else 'index', m.group(2), re.sub(r'\s+', '', m.group(3))))
    for m in re.finditer(r'CREATE SEQUENCE (\S+)', sql, re.I):
        out.add('sequence %s' % m.group(1).rstrip(';'))
    return out


ddl = facts(io.open(sys.argv[1], encoding='utf-8').read())
chartdb = facts(io.open(sys.argv[2], encoding='utf-8').read())
kinds = {}
for f in ddl | chartdb:
    k = f.split(' ', 1)[0]
    kinds.setdefault(k, [0, 0, 0])
    kinds[k][0] += f in ddl
    kinds[k][1] += f in chartdb
    kinds[k][2] += f in ddl and f in chartdb
print('  ' + ', '.join('%s %d/%d (same %d)' % (k, v[0], v[1], v[2]) for k, v in sorted(kinds.items())))
for f in sorted(ddl - chartdb):
    print('  - ' + f)
for f in sorted(chartdb - ddl):
    print('  + ' + f)
# A sequence is the one thing a diagram cannot hold: ChartDB has no element for it.
differing = [f for f in (ddl ^ chartdb) if not f.startswith('sequence ')]
sys.exit(1 if differing else 0)
