package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Lines;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Variables of the REST controller artifact, ported from ControlSrcPublisher.
 * The class skeleton stays in the template; these rules only decide what goes
 * into its slots, plus which endpoint methods survive.
 *
 * JsonView variables are ALWAYS set - real values when the feature is on,
 * empty strings otherwise - because a slot left unset renders its whole line
 * blank, which is not what 2.x does.
 */
public class ControllerBaseRules implements CodeRules {

    @Rule(value = "controller-vars", target = "control", order = 10)
    void vars(EntitySpec e) {
        SourceCode c = ctx(e);

        // An @expose entity is served by the developer-owned extension class;
        // otherwise the core service is injected directly.
        String servicePostfix = e.hasMeta("expose") ? "Service" : "CoreService";

        // A label or description declared on the entity wins over its name.
        String entityLabel = e.metaValue("label");
        if (entityLabel == null) entityLabel = e.varName();
        String entityDesc = e.metaValue("description");
        if (entityDesc == null) entityDesc = e.metaValue("desc");
        if (entityDesc == null) entityDesc = entityLabel;

        // Paging is offered only when the search DTO declares a page size.
        // 2.x pages when the search DTO names a page size - which every
        // @expose entity's does - and a search DTO declared with its own
        // pageSize pages without @expose too (ControlSrcPublisher.isPageable).
        boolean paged = e.pageable() || (c.compatible() && e.searchPageable());
        String searchReturnType = paged ? "Page" : "List";

        // A dedicated search-result DTO takes precedence over the plain one.
        // The DTO 2.x chose through @template, when the runner found one.
        String dtoName = e.config(io.elasticore.base.model.pub.rules.verify.RulesGenRunner.COMPAT_SERVICE_DTO);
        if (dtoName == null) dtoName = String.format("%sDTO", e.getName());
        String searchResultDto = e.searchResultDtoName();
        if (searchResultDto == null) searchResultDto = dtoName;
        // And the search DTO 2.x chose for that pair: the one declared
        // @searchable of the entity (LedgerQuery), not the one the loader
        // derives from its @search fields (LedgerSrchDTO). The service took
        // it already; the controller searched with the other, and only a
        // template model declaring both showed it.
        String searchDtoName = e.config(io.elasticore.base.model.pub.rules.verify.RulesGenRunner.COMPAT_SERVICE_SRCH_DTO);
        if (searchDtoName == null) searchDtoName = e.searchDtoClassName();

        c.var("packageName", e.pkg("control"))
         .var("dtoPackageName", e.pkg("dto"))
         .var("servicePackageName", e.pkg("service"))
         .var("j2eePkgName", "jakarta")
         .var("entityClassName", e.getName())
         .var("className", "%sController", e.getName())
         .var("serviceClassName", "%s%s", e.getName(), servicePostfix)
         .var("mapperName", "%sMapper", e.domainClassName())
         .var("entityName", e.varName())
         .var("entityLabel", entityLabel)
         .var("entityDesc", entityDesc)
         .var("domainName", e.domainName())
         .var("apiPath", e.apiPath())
         .var("dtoClassName", dtoName)
         .var("keyDtoClassName", "%sKeyDTO", e.getName())
         .var("searchDTOClassName", searchDtoName)
         .var("searchResultDTOClassName", searchResultDto)
         .var("searchReturnType", searchReturnType);

        // The skeleton imports the DTOs it names one by one; a search-result
        // DTO is one more, and a model without one keeps its lines.
        c.slot("searchResultImport");
        if (!searchResultDto.equals(dtoName)) {
            c.varLine(
                    "searchResultImport", c.syntax().importLine(String.format("%s.%s", e.pkg("dto"), searchResultDto)));
        }

        primaryKeyVars(c, e);
        if (!c.compatible() && c.syntax() != Syntax.TYPESCRIPT) schemaInfoAnswer(c, e, dtoName);

        if (e.jsonView()) {
            // The import slot has a line to itself; the method slots sit
            // inline ahead of the mapping they precede, so each of those has
            // to close its own line.
            Syntax syntax = c.syntax();
            String readView = Lines.leading(String.format("    @JsonView(%s)",
                    syntax.classLiteral("Views.Read")));

            c.varLines("jsonViewImport", java.util.Arrays.asList(
                        "",
                        syntax.importLine("com.fasterxml.jackson.annotation.JsonView"),
                        syntax.importLine(String.format("%s.Views", e.pkg("dto")))))
             .var("createMethodJsonView", readView)
             .var("createParamJsonView", "@JsonView(%s) ", syntax.classLiteral("Views.Create"))
             .var("updateMethodJsonView", readView)
             .var("updateParamJsonView", "@JsonView(%s) ", syntax.classLiteral("Views.Update"))
             .var("readMethodJsonView", readView)
             .var("searchMethodJsonView", readView)
             .var("batchParamJsonView", "@JsonView(%s) ", syntax.classLiteral("Views.Update"));
        } else {
            c.var("createMethodJsonView", "")
             .var("readMethodJsonView", "")
             .var("searchMethodJsonView", "")
             .var("updateMethodJsonView", "")
             .var("createParamJsonView", "")
             .var("updateParamJsonView", "")
             .var("batchParamJsonView", "");
        }
    }

    /**
     * What GET /schema/info returns (issue 373): with env.yml config: schemaInfo: model, the runtime's answer from
     * the model, SchemaInfo.answer("shop", "Order"), which leaves DTOUtils unused; without it, the line it always
     * had. Always set: a slot left unset renders its line blank. A skeleton of the project's without the slot
     * answers as before, and the build says so.
     */
    static void schemaInfoAnswer(SourceCode c, EntitySpec e, String dtoName) {
        String setting = e.config(io.elasticore.base.model.pub.rules.SchemaCatalog.SETTING);
        boolean model = io.elasticore.base.model.pub.rules.SchemaCatalog.asked(setting);
        c.var(
                io.elasticore.base.model.pub.rules.SchemaCatalog.SLOT,
                io.elasticore.base.model.pub.rules.SchemaCatalog.answer(
                        model, c.syntax() == Syntax.KOTLIN, e.domainName(), e.getName(), dtoName));
        if (!model) return;
        c.dropUnusedImports();
        String problem = io.elasticore.base.model.pub.rules.SchemaCatalog.skeletonProblem(
                e.domainName(), e.getName(), c.skeleton());
        if (problem != null) SourceCode.dslWarnOnce(problem);
    }

    /**
     * Path, parameter list and argument list of the by-id endpoints. Every
     * primary key field takes part, so a composite key produces
     * "/{a}/{b}" and a two-argument signature.
     */
    private void primaryKeyVars(SourceCode c, EntitySpec e) {
        StringBuilder path = new StringBuilder();
        StringBuilder params = new StringBuilder();
        StringBuilder args = new StringBuilder();

        String pkType = "";
        boolean isSinglePrimitivePk = false;
        String singlePrimitivePkType = "";
        int pkCount = 0;

        for (FieldSpec f : e.fields()) {
            if (!f.hasDsl("id") && !f.hasDsl("pk")) continue;
            pkCount++;

            if (path.length() > 0) {
                params.append(" ,");
                args.append(" ,");
            }
            path.append(String.format("/{%s}", f.name()));
            params.append(String.format("@PathVariable(%s) %s", RuleText.quote(f.name()),
                    c.syntax().parameter(f.typeName(), f.name())));
            args.append(f.name());

            if (pkType.isEmpty()) pkType = f.typeName();
        }

        if (pkCount == 1) {
            isSinglePrimitivePk = true;
            singlePrimitivePkType = pkType;
        } else if (pkCount > 1) {
            // A composite key is addressed through its generated identity class.
            pkType = String.format("%sIdentity", e.getName());
        }

        c.var("pkPathInfo", path.toString())
         .var("pkParamInfo", params.toString())
         .var("pkFieldInfo", args.toString())
         .var("pkType", pkType)
         .var("isSinglePrimitivePk", String.valueOf(isSinglePrimitivePk))
         .var("singlePrimitivePkType", singlePrimitivePkType);
    }

    /**
     * Endpoint selection per entity. The template stays the single source of
     * the method shapes; DSL meta annotations decide which methods survive:
     *
     *   meta: entity @expose @readonly
     *     - keeps only read/search/schemaInfo
     *   meta: entity @expose(20, methods="read,search")
     *     - serves only the methods listed (3.0 output; see exposeOmitted)
     *   meta: entity @expose @restExclude(deleteById,batchUpdate)
     *     - drops the listed endpoint methods (deprecated for methods)
     *
     * User rule sets may call excludeMethod/addMethod under any condition
     * of their own.
     */
    @Rule(value = "controller-method-filter", target = "control", order = 20)
    void methodFilter(EntitySpec e) {
        if (e.hasMeta("readonly")) {
            ctx(e).excludeMethod("create", "update", "batchUpdate", "deleteBatch", "deleteById");
        }
        for (String id : restExcluded(e, !ctx(e).compatible())) ctx(e).excludeMethod(id);
        if (!ctx(e).compatible()) {
            for (String id : exposeOmitted(e)) ctx(e).excludeMethod(id);
        }
    }

    /**
     * The inbound port promises only what the controller calls: a write the
     * entity does not serve is not on its use case either. The service keeps
     * every method - the domain may still call them - and implementing a port
     * that asks for less still compiles. Reads stay on the port: findById and
     * findBySearch are what the rest of the application reaches it for.
     * Before the port's surface (HexUseCaseRules, order 10).
     */
    @Rule(value = "expose-methods-port", target = "usecase", order = 5)
    void exposedPort(EntitySpec e) {
        if (ctx(e).compatible()) return;
        for (String id : exposeOmitted(e)) {
            if ("create".equals(id)) ctx(e).excludeMethod("save");
            else if ("update".equals(id)) ctx(e).excludeMethod("update");
            else if ("batchUpdate".equals(id)) ctx(e).excludeMethod("batchUpdate");
            else if ("deleteBatch".equals(id)) ctx(e).excludeMethod("delete");
            else if ("deleteById".equals(id)) ctx(e).excludeMethod("deleteById");
        }
    }

    /** The names @expose(methods="...") takes, and the controller methods each stands for. */
    private static final java.util.Map<String, String[]> EXPOSE_METHODS = exposeMethods();

    private static java.util.Map<String, String[]> exposeMethods() {
        java.util.Map<String, String[]> m = new java.util.LinkedHashMap<String, String[]>();
        m.put("create", new String[] {"create"});
        m.put("read", new String[] {"read"});
        m.put("search", new String[] {"search"});
        m.put("update", new String[] {"update", "batchUpdate"});
        m.put("delete", new String[] {"deleteBatch", "deleteById"});
        // POST /export (issue 271): only where listed - not a section of the skeleton, a method added to it.
        m.put("export", new String[] {EXPORT});
        // One of the two each (issue 172): edited and deleted a row at a time, or in batches.
        m.put("updateOne", new String[] {"update"});
        m.put("updateBatch", new String[] {"batchUpdate"});
        m.put("deleteOne", new String[] {"deleteById"});
        m.put("deleteBatch", new String[] {"deleteBatch"});
        return java.util.Collections.unmodifiableMap(m);
    }

    /** The name as the map has it (updateOne for updateone), or null for one it does not know. */
    private static String knownName(String name) {
        for (String key : EXPOSE_METHODS.keySet()) {
            if (key.equalsIgnoreCase(name)) return key;
        }
        return null;
    }

    /** Whether @expose says schema=false: GET /schema/info is not served. */
    static boolean schemaLeftOut(EntitySpec e) {
        if (!e.hasMeta("expose")) return false;
        for (java.util.Map.Entry<String, String> en : e.metaProperties("expose").entrySet()) {
            if ("schema".equalsIgnoreCase(en.getKey())) return "false".equalsIgnoreCase(unquoted(en.getValue()));
        }
        return false;
    }

    private static String unquoted(String value) {
        String v = value == null ? "" : value.trim();
        if (v.length() >= 2 && (v.startsWith("\"") || v.startsWith("'"))) v = v.substring(1, v.length() - 1);
        return v.trim();
    }

    /** The method names @expose(methods="...") accepts, in the order the guides list them. */
    public static java.util.Set<String> exposeMethodNames() {
        return EXPOSE_METHODS.keySet();
    }

    /** The methods @expose(methods="...") lists, as written, or null when it says none. Methods= is read too. */
    static String exposeMethodsText(EntitySpec e) {
        if (!e.hasMeta("expose")) return null;
        for (java.util.Map.Entry<String, String> en : e.metaProperties("expose").entrySet()) {
            if ("methods".equalsIgnoreCase(en.getKey())) return en.getValue();
        }
        return null;
    }

    private static final java.util.regex.Pattern NAME_SEPARATOR = java.util.regex.Pattern.compile("[,\\s]+");

    /** The names of a methods list, lower-cased: Read is read. */
    private static java.util.List<String> namesOf(String text) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String name : NAME_SEPARATOR.split(text, -1)) {
            if (!name.isEmpty()) names.add(name.toLowerCase(java.util.Locale.ROOT));
        }
        return names;
    }

    /**
     * The controller section ids @expose(methods="...") leaves out: every
     * method of a name it does not list. Empty when it lists nothing - the
     * entity is served in full, as @expose alone has always done. A name it
     * does not know serves nothing (exposeProblems says so): a typo answers
     * with fewer endpoints, never with more.
     */
    public static java.util.Set<String> exposeOmitted(EntitySpec e) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (schemaLeftOut(e)) out.add("schemaInfo");
        String text = exposeMethodsText(e);
        if (text == null) return out;
        // The section ids the listed names serve; every other one is left out.
        java.util.Set<String> served = new java.util.HashSet<String>();
        for (String name : namesOf(text)) {
            String known = knownName(name);
            if (known != null) served.addAll(java.util.Arrays.asList(EXPOSE_METHODS.get(known)));
        }
        for (String[] ids : EXPOSE_METHODS.values()) {
            for (String id : ids) {
                // export is added where listed (exports), not taken out where not: the skeleton has no such
                // section, and naming it here would narrow - and so re-render - every listed controller.
                if (!served.contains(id) && !EXPORT.equals(id)) out.add(id);
            }
        }
        return out;
    }

    /** The section id, and the @expose(methods) name, of POST /export. */
    public static final String EXPORT = "export";

    /**
     * Whether @expose(methods="...") lists export (issue 271): POST /export is served - in the 3.0 output only. Without
     * methods the entity keeps the five it has; export comes only where it is listed.
     */
    public static boolean exports(EntitySpec e) {
        return listsExport(exposeMethodsText(e));
    }

    /** Whether a methods list, as @expose(methods="...") writes it, names export. */
    public static boolean listsExport(String methodsText) {
        return methodsText != null && namesOf(methodsText).contains(EXPORT);
    }

    /**
     * POST /export where @expose(methods) lists it (issue 271): the search's rows as a CSV file, or an .xlsx workbook
     * where Apache POI is on the application's classpath, written by the runtime's SearchExport. The controller only
     * wires it: the body's search DTO, the order with the key after it, and every page of the service's own
     * findBySearch - the same conditions, access check and @owner filter as POST /search. After the method filter (20);
     * a rule set that excludes "export" keeps it out.
     */
    @Rule(value = "controller-export", target = "control", order = 30)
    void export(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible()
                || !exports(e)
                || c.isMethodExcluded(EXPORT)
                || e.pkFields().isEmpty()) return;
        boolean kotlin = c.syntax() == Syntax.KOTLIN;
        boolean paged = "Page".equals(c.varValue("searchReturnType"));
        String srch = c.varValue("searchDTOClassName");
        String row = c.varValue("searchResultDTOClassName");
        String service = e.varName() + "Service";
        String runtime = "io.elasticore.springboot3.export.SearchExport";
        StringBuilder keys = new StringBuilder();
        for (FieldSpec f : e.pkFields()) keys.append(", ").append(RuleText.quote(f.name()));
        String view = e.jsonView()
                ? String.format(kotlin ? "%s.Views.Read::class.java" : "%s.Views.Read.class", e.pkg("dto"))
                : "null";
        String rowClass = kotlin ? row + "::class.java" : row + ".class";
        // The export reads pages of its own size; under @expose(maxPageSize=N) a page is never larger than N,
        // which the search answers.
        Integer max = e.declaredMaxPageSize();
        String size = max == null ? "size" : String.format(kotlin ? "minOf(size, %d)" : "Math.min(size, %d)", max);
        String of = String.format(
                "%s.of(%s, %s, %s, %s)",
                runtime, RuleText.quote(e.domainName()), RuleText.quote(e.getName()), rowClass, view);

        StringBuilder m = new StringBuilder();
        m.append(String.format(
                        "    @Operation(summary = \"Export the %s search as a CSV file, or as an .xlsx workbook"
                                + " where Apache POI is present\")%n",
                        e.getName()))
                .append(String.format("    @PostMapping(\"/%s\")%n", EXPORT));
        if (kotlin) {
            m.append(String.format("    fun export(@Valid @RequestBody request: %s.Request<%s>,%n", runtime, srch))
                    .append("               httpRequest: jakarta.servlet.http.HttpServletRequest,\n")
                    .append("               httpResponse: jakarta.servlet.http.HttpServletResponse) {\n")
                    .append(String.format("        val searchDTO = request.search ?: %s()%n", srch))
                    .append(String.format(
                            "        searchDTO.sortCode = %s.sortCode(request.sortCode, searchDTO.sortCode,"
                                    + " searchDTO.sortColumn, searchDTO.sortAscending%s)%n",
                            runtime, keys))
                    .append("        searchDTO.sortColumn = null\n");
            m.append(String.format("        %s%n", of));
            if (paged) {
                m.append("            .pages(request, httpRequest, httpResponse) { page, size ->\n")
                        .append("                searchDTO.pageNumber = page\n")
                        .append(String.format("                searchDTO.pageSize = %s%n", size))
                        .append(String.format("                %s.findBySearch(searchDTO)%n", service))
                        .append("            }\n");
            } else {
                m.append(String.format(
                        "            .list(request, httpRequest, httpResponse) { %s.findBySearch(searchDTO) }%n",
                        service));
            }
            m.append("    }");
        } else {
            m.append(String.format(
                            "    public void export(@Valid @RequestBody %s.Request<%s> request,%n", runtime, srch))
                    .append("                       jakarta.servlet.http.HttpServletRequest httpRequest,\n")
                    .append("                       jakarta.servlet.http.HttpServletResponse httpResponse)"
                            + " throws Exception {\n")
                    .append(String.format(
                            "        %s searchDTO = request.getSearch() != null ? request.getSearch() : new %s();%n",
                            srch, srch))
                    .append(String.format(
                            "        searchDTO.setSortCode(%s.sortCode(request.getSortCode(), searchDTO.getSortCode(),"
                                    + " searchDTO.getSortColumn(), searchDTO.getSortAscending()%s));%n",
                            runtime, keys))
                    // The order is the sort code now: a sortColumn left beside it would win over it, key and all.
                    .append("        searchDTO.setSortColumn(null);\n");
            if (paged) {
                m.append(String.format("        %s%n", of))
                        .append("                .pages(request, httpRequest, httpResponse, (page, size) -> {\n")
                        .append("                    searchDTO.setPageNumber(page);\n")
                        .append(String.format("                    searchDTO.setPageSize(%s);%n", size))
                        .append(String.format("                    return %s.findBySearch(searchDTO);%n", service))
                        .append("                });\n");
            } else {
                m.append(String.format("        %s%n", of))
                        .append(String.format(
                                "                .list(request, httpRequest, httpResponse, () -> %s.findBySearch(searchDTO));%n",
                                service));
            }
            m.append("    }");
        }
        c.addMethod(m.toString().replace("\r\n", "\n"));
    }

    /**
     * What is wrong with an entity's endpoint selection, one sentence each,
     * for the run to print as DSL warnings: a name @expose(methods) does not
     * know, a list that names nothing, a parameter of @expose other than
     * methods, and @restExclude, which methods replaces.
     */
    public static java.util.List<String> exposeProblems(EntitySpec e) {
        if (!e.hasMeta("expose")) return java.util.Collections.emptyList();
        java.util.List<String> out = new java.util.ArrayList<String>();
        String names = String.join(", ", EXPOSE_METHODS.keySet());
        for (java.util.Map.Entry<String, String> en : e.metaProperties("expose").entrySet()) {
            String key = en.getKey();
            if ("schema".equalsIgnoreCase(key)) {
                String v = unquoted(en.getValue());
                if (!"true".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
                    out.add(String.format(
                            "[%s] @expose(schema=%s): schema is true or false; GET /schema/info is served.",
                            e.getName(), en.getValue()));
                }
            } else if ("maxPageSize".equalsIgnoreCase(key)) {
                if (EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap(key, en.getValue())) == null) {
                    out.add(String.format(
                            "[%s] @expose(maxPageSize=%s): maxPageSize is a whole number 1 or more; the search"
                                    + " answers pages of up to %d.",
                            e.getName(), en.getValue(), EntitySpec.DEFAULT_MAX_PAGE_SIZE));
                }
            } else if (!"methods".equalsIgnoreCase(key) && !"pageSize".equalsIgnoreCase(key)) {
                out.add(String.format(
                        "[%s] @expose(%s=...): @expose takes pageSize=N, maxPageSize=N, methods=\"...\" and"
                                + " schema=false; %s is ignored.",
                        e.getName(), key, key));
            }
        }
        String text = exposeMethodsText(e);
        if (text != null) {
            boolean any = false;
            java.util.List<String> listed = namesOf(text);
            for (String name : listed) {
                if (knownName(name) != null) {
                    any = true;
                } else {
                    out.add(String.format(
                            "[%s] @expose(methods=\"%s\"): %s is not one of %s; it serves nothing.",
                            e.getName(), text, name, names));
                }
            }
            if (!any) {
                out.add(String.format(
                        "[%s] @expose(methods=\"%s\") names none of %s: the controller serves" + " none of them.",
                        e.getName(), text, names));
            }
            if (e.hasMeta("readonly")) {
                for (String write : new String[] {
                    "create", "update", "delete", "updateone", "updatebatch", "deleteone", "deletebatch"
                }) {
                    if (listed.contains(write)) {
                        out.add(String.format(
                                "[%s] @expose(methods=\"%s\") lists %s, which @readonly takes away;"
                                        + " drop one of the two.",
                                e.getName(), text, write));
                    }
                }
            }
        }
        if (e.hasMeta("restexclude")) out.add(restExcludeDeprecation(e));
        return java.util.Collections.unmodifiableList(out);
    }

    /**
     * The deprecation of an entity's @restExclude, with the methods list that
     * serves the same endpoints - or, where none does (it takes PUT /batch and
     * keeps PUT /, or takes GET /schema/info, which every list keeps), the
     * nearest one and what it changes. The nearest serves fewer, never more.
     */
    public static String restExcludeDeprecation(EntitySpec e) {
        java.util.Set<String> gone = restExcluded(e, true);
        if (e.hasMeta("readonly")) {
            gone.addAll(java.util.Arrays.asList("create", "update", "batchUpdate", "deleteBatch", "deleteById"));
        }
        // Every combination has its list now (issue 172): a whole pair by its name,
        // one of a pair by its own, and GET /schema/info left out by schema=false.
        java.util.List<String> kept = new java.util.ArrayList<String>();
        for (String name : new String[] {"create", "read", "search"}) {
            if (!gone.contains(name)) kept.add(name);
        }
        pair(kept, gone, "update", "update", "updateOne", "batchUpdate", "updateBatch");
        pair(kept, gone, "delete", "deleteById", "deleteOne", "deleteBatch", "deleteBatch");
        String list = String.join(",", kept);
        String schema = gone.contains("schemaInfo") ? ", schema=false" : "";
        return String.format(
                "[%s] @restExclude is deprecated: list what the controller serves instead,"
                        + " @expose(methods=\"%s\"%s). It still applies.",
                e.getName(), list, schema);
    }

    /** The name for what is left of a pair: both, one of the two, or none. */
    private static void pair(
            java.util.List<String> kept,
            java.util.Set<String> gone,
            String both,
            String firstId,
            String firstName,
            String secondId,
            String secondName) {
        boolean first = !gone.contains(firstId);
        boolean second = !gone.contains(secondId);
        if (first && second) kept.add(both);
        else if (first) kept.add(firstName);
        else if (second) kept.add(secondName);
    }

    /**
     * The method ids @restExclude names - section ids of the service
     * (save, update, batchUpdate, delete, deleteById, updateBySpecification)
     * and of the controller (create, read, search, update, batchUpdate,
     * deleteBatch, deleteById, schemaInfo). In the clean output a method
     * also goes with what it calls, so naming one never leaves a caller
     * that does not compile: update takes batchUpdate (it loops over
     * update), deleteById takes delete (the list delete calls it) and
     * deleteBatch, delete takes deleteBatch, save takes create. The 2.x
     * output reads the list as written.
     */
    public static java.util.Set<String> restExcluded(EntitySpec e, boolean clean) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        String exclude = e.metaValue("restexclude");
        if (exclude != null && !exclude.trim().isEmpty()) {
            for (String id : exclude.split("[,\\s]+")) {
                if (!id.isEmpty()) out.add(id);
            }
        }
        // An abstract entity is never made as itself: its rows are its subclasses'.
        if (clean && e.isAbstractEntity()) out.add("save");
        return clean ? io.elasticore.base.model.pub.rules.SourceCode.withCallers(out) : out;
    }
}
