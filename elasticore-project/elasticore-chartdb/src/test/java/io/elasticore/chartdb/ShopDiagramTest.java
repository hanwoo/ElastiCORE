package io.elasticore.chartdb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The online shop diagram (samples/shop), to a blueprint and back.
 *
 * The diagram uses every construct ChartDB's diagram format has. What the DSL has a word for goes into the
 * blueprint; the rest - positions, colours, areas, notes, an index's type, a check constraint - is the
 * diagram's alone and stays in the diagram file, which to-json --base brings the blueprint's changes into.
 */
class ShopDiagramTest {

    private static File sample() {
        return new File(System.getProperty("chartdb.samples"), "shop/shop_chartdb.json");
    }

    @Test
    void comesBackCharacterForCharacter(@TempDir Path work) throws Exception {
        ChartDbConverter.Result result = ChartDbConverter.verify(sample(), work.toFile());

        assertEquals(new ArrayList<String>(), result.lost, "what the round trip changed");
        assertEquals(new ArrayList<String>(), result.dslMessages, "what the DSL loader said");
        // Line ends apart: a checkout may hold the sample with either.
        String cr = String.valueOf((char) 13);
        assertEquals(ChartDbConverter.read(sample()).replace(cr, ""),
                ChartDbConverter.read(new File(work.toFile(), "shop_chartdb.json")).replace(cr, ""));
    }

    @Test
    void theModelIsInTheDslAndThePictureIsNot(@TempDir Path work) throws Exception {
        DslWriter.Options options = new DslWriter.Options();
        options.domain = "shop";
        options.basePackage = "com.acme.shop";
        ChartDbConverter.Result result = ChartDbConverter.toYaml(sample(), work.toFile(), options, false);
        assertEquals(28, result.tables);

        String catalog = ChartDbConverter.read(new File(work.toFile(), "shop/model/catalog.yml"));
        // a table and its schema; a column with its size, NOT NULL and UNIQUE; a comment
        assertTrue(catalog.contains("meta: entity @table(products) @schema(catalog)"), catalog);
        assertTrue(catalog.contains("code:         string(40)! @unique -- 상품 코드"), catalog);
        // a foreign key is a reference to the entity; a self reference too
        assertTrue(catalog.contains("category:     Category! -- 분류"), catalog);
        assertTrue(catalog.contains("parent:    Category -- 상위 분류"), catalog);
        // a composite key that is two foreign keys keeps its columns
        assertTrue(catalog.contains("productId: long @id @fk(Product.id) -- 상품"), catalog);
        // an enum column with its default; a column type the DSL lacks; an array
        assertTrue(catalog.contains("status:       ProductStatus! @default(ProductStatus.DRAFT)"), catalog);
        assertTrue(catalog.contains("attributes:   string @columnDef('jsonb')"), catalog);
        assertTrue(catalog.contains("keywords:     string[] @columnDef('varchar(50)[]')"), catalog);
        // an index, a column check that is also a range
        assertTrue(catalog.contains("@Index(name=\"idx_products_category_status\", columnList=\"category_id,status\")"), catalog);
        // A check constraint is no word of the DSL: its range is; the constraint stays in the diagram.
        assertFalse(catalog.contains("@check"), catalog);
        assertTrue(catalog.contains("@min(1) @max(5) -- "), catalog);
        // a comment with '=' is quoted so that the loader reads it whole
        assertTrue(catalog.contains("-- \"깊이 (1 = 대분류)\""), catalog);

        String sales = ChartDbConverter.read(new File(work.toFile(), "shop/model/sales.yml"));
        assertTrue(sales.contains("order:           Order! @OneToOne -- 주문"), sales);              // one to one
        assertTrue(sales.contains("products:     List<Product> @ManyToMany"), sales);                // many to many
        assertTrue(sales.contains("shippingAddress: PostalAddress! @Embedded -- 배송지"), sales);     // composite type

        String report = ChartDbConverter.read(new File(work.toFile(), "shop/model/report.yml"));
        assertTrue(report.contains("meta: entity @immutable @table(v_product_stock) @schema(report)"), report);

        String enums = ChartDbConverter.read(new File(work.toFile(), "shop/model/enum.yml"));
        assertTrue(enums.contains("RETURN:   \"return\""), enums);       // a value that is no constant name

        // Nothing of ChartDB's is written beside the blueprint: the blueprint is env.yml and model/*.yml.
        for (String written : result.written) {
            String path = written.replace('\\', '/');
            assertTrue(path.endsWith("/env.yml") || path.contains("/model/"), path);
        }
        assertFalse(new File(work.toFile(), "chartdb.yml").exists());
        // What was not carried is said, by kind.
        assertTrue(result.notCarried.containsKey("position, colour, area"), result.notCarried.keySet().toString());
        assertTrue(result.notCarried.containsKey("areas"), result.notCarried.keySet().toString());
        assertTrue(result.notCarried.containsKey("notes"), result.notCarried.keySet().toString());
    }

    @Test
    void anEditOfTheDslIsBroughtIntoTheDiagramAndNothingElse(@TempDir Path work) throws Exception {
        DslWriter.Options options = new DslWriter.Options();
        options.domain = "shop";
        ChartDbConverter.toYaml(sample(), work.toFile(), options, false);

        // A column added and one new table - in the DSL only.
        File catalog = new File(work.toFile(), "shop/model/catalog.yml");
        String text = ChartDbConverter.read(catalog)
                .replace("      name: string(50)! @unique -- 태그 이름",
                        "      name: string(50)! @unique -- 태그 이름\n      color: string(7) -- 태그 색")
                + "\n  Wishlist:\n    meta: entity @schema(catalog)\n    fields:\n      id: long @id @sequence\n"
                + "      user: User!\n      product: Product!\n";
        ChartDbConverter.write(catalog, text);

        File json = new File(work.toFile(), "edited.json");
        ChartDbConverter.Result result = ChartDbConverter.toDiagram(work.toFile(), json, null,
                new ChartDbConverter.Drawing(), sample());
        assertEquals(new ArrayList<String>(), result.dslMessages);
        assertEquals(29, result.tables);
        assertEquals(36, result.relationships);
        assertEquals("[catalog.tags.color added (varchar(7) -- 태그 색), table catalog.wishlist added,"
                        + " relationship catalog.wishlist.user_id>member.users.id added,"
                        + " relationship catalog.wishlist.product_id>catalog.products.id added]",
                result.applied.toString());

        // Every other element is the sample's: the same ids, places, colours, areas and notes.
        List<String> warnings = new ArrayList<String>();
        Map<String, Object> before = ChartDbIo.named(Json.parseObject(ChartDbConverter.read(sample())), warnings);
        Map<String, Object> after = ChartDbIo.named(Json.parseObject(ChartDbConverter.read(json)), warnings);
        assertEquals(new ArrayList<String>(), warnings);
        assertEquals(before.get("areas"), after.get("areas"));
        assertEquals(before.get("notes"), after.get("notes"));
        assertEquals(before.get("dependencies"), after.get("dependencies"));
        Map<String, Object> tags = null, wishlist = null, products = null, productsBefore = null;
        for (Map<String, Object> t : ChartDbIo.maps(after.get("tables"))) {
            if ("tags".equals(t.get("name"))) tags = t;
            if ("wishlist".equals(t.get("name"))) wishlist = t;
            if ("products".equals(t.get("name"))) products = t;
        }
        for (Map<String, Object> t : ChartDbIo.maps(before.get("tables"))) {
            if ("products".equals(t.get("name"))) productsBefore = t;
        }
        assertNotNull(tags);
        assertNotNull(wishlist);
        assertEquals(productsBefore, products, "a table the blueprint did not change is as it was");
        assertEquals(3, ChartDbIo.list(tags.get("fields")).size(), "the new column is drawn");
        assertTrue(((Number) wishlist.get("y")).doubleValue() > ((Number) products.get("y")).doubleValue(),
                "the new table is under the picture");
        // And the blueprint as it now is, once more into that file: nothing left to change.
        ChartDbConverter.Result again = ChartDbConverter.toDiagram(work.toFile(), json, null,
                new ChartDbConverter.Drawing(), json);
        assertEquals(new ArrayList<String>(), again.applied);
        assertEquals(new ArrayList<String>(), again.written);
    }
}
