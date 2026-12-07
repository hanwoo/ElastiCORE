package io.elasticore.sample.mybatis.petstore;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The shop as a browser uses it - browse, sign up and in, check out, look at
 * the orders - over the generated MyBatis mappers. Run on H2 (ShopFlowTest)
 * and on Oracle, PostgreSQL and SQL Server (ShopFlowOnDatabasesTest), each on
 * the migrations the generator wrote for it and the same catalog: the identity
 * columns number it 1, 2, 3 ... so Fish is category 1, Dogs 2, item 1 is the
 * large Angelfish at 10.00 and item 2 the toothless one at 10.00.
 */
abstract class ShopFlow {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired StatementCounter statements;

    static final String CARD = "\"creditCard\":{\"creditCardNumber\":\"4111111111111111\",\"creditCardType\":\"VISA\",\"creditCardExpDate\":\"12/30\"}";

    /** Counts the statements MyBatis prepares, so a test can say how many a request took. */
    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
    static class StatementCounter implements Interceptor {
        final List<String> sql = new CopyOnWriteArrayList<String>();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            sql.add(((StatementHandler) invocation.getTarget()).getBoundSql().getSql());
            return invocation.proceed();
        }
    }

    @TestConfiguration
    static class Counting {
        @Bean
        StatementCounter statementCounter() {
            return new StatementCounter();
        }
    }

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    MockHttpSession signIn(String login, String password) throws Exception {
        MvcResult r = mvc.perform(json(post("/api/petstore/customer/signin"),
                        "{\"login\":\"" + login + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    static String customer(String login) {
        return "{\"login\":\"" + login + "\",\"password\":\"force-1234\","
                + "\"firstName\":\"F\",\"lastName\":\"L\",\"role\":\"A\",\"homeAddress\":{\"street1\":\"1 Main St\","
                + "\"city\":\"Mos Eisley\",\"zipcode\":\"12345\",\"countryCode\":\"US\"}}";
    }

    MockHttpSession signUp(String login) throws Exception {
        mvc.perform(json(post("/api/petstore/customer"), customer(login)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("U"))
                .andExpect(jsonPath("$.password").doesNotExist());
        return signIn(login, "force-1234");
    }

    String placeOrder(MockHttpSession who, String lines) throws Exception {
        MvcResult placed = mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":" + lines + "," + CARD + "}")
                        .session(who))
                .andExpect(status().isOk()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(placed.getResponse().getContentAsString(), "$.orderId");
    }

    long linesOf(String orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ps_order_line WHERE order_order_id = ?", Long.class, orderId);
    }

    @Test
    void aVisitorBrowsesTheCatalog() throws Exception {
        mvc.perform(json(post("/api/petstore/category/search"), "{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(5)));
        // @sort(name+): a search that names no order is in name order (stored: Angelfish, Tiger Shark, Koi, Goldfish).
        mvc.perform(json(post("/api/petstore/product/search"), "{\"categoryCategoryId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Angelfish", "Goldfish", "Koi", "Tiger Shark")));
        mvc.perform(json(post("/api/petstore/product/search"), "{\"categoryCategoryId\":1,\"sortCode\":\"name-\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Tiger Shark"));
        // The joined product's name, read with the item in the same statement.
        mvc.perform(json(post("/api/petstore/item/search"), "{\"name\":\"Puppy\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].productName").exists());
        // Money searched by a range: the items from 100.00 to 120.00.
        mvc.perform(json(post("/api/petstore/item/search"), "{\"unitCostFrom\":100,\"unitCostTo\":120,\"pageSize\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(8)))
                .andExpect(jsonPath("$.content[*].unitCost", everyItem(org.hamcrest.Matchers.anyOf(is(100.0), is(120.0)))));
        mvc.perform(get("/api/petstore/item/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitCost").value(10.00));
    }

    /**
     * One search box (ProductSrchDTO.keyword @search(words:name, description, category.name)), in the mapper XML:
     * every word has to be found, each in any of the fields, ignoring case and as written; the category is joined
     * LEFT, so a product without one is still found (issue 410) - as the JPA pet store's WordsSearchCheck.
     */
    @Test
    void oneSearchBoxFindsEveryWordInAnyField() throws Exception {
        MockHttpSession admin = signIn("admin", "admin");
        List<Long> productIds = new java.util.ArrayList<Long>();
        Long categoryId = null;
        try {
            categoryId = created(admin, "/api/petstore/category",
                    "{\"name\":\"Wordy Reptiles\",\"description\":\"cold blooded\"}", "$.categoryId");
            productIds.add(created(admin, "/api/petstore/product", "{\"name\":\"Wordy Iguana\","
                    + "\"description\":\"green and calm\",\"categoryCategoryId\":" + categoryId + "}", "$.productId"));
            productIds.add(created(admin, "/api/petstore/product", "{\"name\":\"Wordy Gecko\","
                    + "\"description\":\"sticky feet, 100% cute\",\"categoryCategoryId\":" + categoryId + "}", "$.productId"));
            productIds.add(created(admin, "/api/petstore/product",
                    "{\"name\":\"Wordy Stone\",\"description\":\"no category at all\"}", "$.productId"));

            assertThat(productNames("wordy REPTILES")).containsExactly("Wordy Gecko", "Wordy Iguana");
            assertThat(productNames("wordy green")).containsExactly("Wordy Iguana");
            assertThat(productNames("  wordy　  category ")).containsExactly("Wordy Stone");
            assertThat(productNames("wordy 100%")).containsExactly("Wordy Gecko");
            assertThat(productNames("wordy 100_")).isEmpty();
            assertThat(productNames("wordy nothing-like-this")).isEmpty();
            // With the other conditions: an AND.
            mvc.perform(json(post("/api/petstore/product/search"),
                            "{\"keyword\":\"wordy\",\"categoryCategoryId\":" + categoryId + "}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[*].name").value(contains("Wordy Gecko", "Wordy Iguana")));
        } finally {
            for (Long id : productIds) mvc.perform(delete("/api/petstore/product/" + id).session(admin));
            if (categoryId != null) mvc.perform(delete("/api/petstore/category/" + categoryId).session(admin));
        }
    }

    private Long created(MockHttpSession who, String path, String body, String id) throws Exception {
        MvcResult r = mvc.perform(json(post(path), body).session(who)).andExpect(status().isOk()).andReturn();
        return ((Number) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), id)).longValue();
    }

    private List<String> productNames(String keyword) throws Exception {
        MvcResult r = mvc.perform(json(post("/api/petstore/product/search"),
                        "{\"keyword\":\"" + keyword + "\",\"pageSize\":50}"))
                .andExpect(status().isOk()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.content[*].name");
    }

    @Test
    void aVisitorCannotChangeTheCatalogNorOrder() throws Exception {
        mvc.perform(json(post("/api/petstore/category"), "{\"name\":\"Fake\",\"description\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":1,\"quantity\":1}]," + CARD + "}"))
                .andExpect(status().isUnauthorized());
        MockHttpSession user = signIn("user", "user");
        mvc.perform(json(post("/api/petstore/category"), "{\"name\":\"Fake\",\"description\":\"x\"}").session(user))
                .andExpect(status().isForbidden());
        // Customers are read by their owner: a user's search finds themselves alone.
        mvc.perform(json(post("/api/petstore/customer/search"), "{}").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].login").value("user"))
                .andExpect(jsonPath("$.content[0].homeAddress.street1").value("The User Boulevard"));
        mvc.perform(delete("/api/petstore/item/1").session(user))
                .andExpect(status().isForbidden());
    }

    @Test
    void aWrongPasswordIsRefusedAndSigningOutEndsTheSession() throws Exception {
        mvc.perform(json(post("/api/petstore/customer/signin"), "{\"login\":\"user\",\"password\":\"nope\"}"))
                .andExpect(status().isUnauthorized());
        MockHttpSession user = signIn("user", "user");
        mvc.perform(get("/api/petstore/customer/me").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value("user"));
        mvc.perform(post("/api/petstore/customer/signout").session(user))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/petstore/customer/me").session(user))
                .andExpect(status().isUnauthorized());
    }

    /** An order and its lines are written together, priced by the shop, and read back together. */
    @Test
    void aCustomerChecksOutAndTheShopPricesTheCart() throws Exception {
        MockHttpSession user = signIn("user", "user");
        // The client claims a price of 0.01; the shop charges the catalog's.
        String cart = "{\"lines\":[{\"itemId\":1,\"quantity\":2,\"unitCost\":0.01},{\"itemId\":2,\"quantity\":1}]," + CARD + "}";
        MvcResult placed = mvc.perform(json(post("/api/petstore/purchaseOrder"), cart).session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLC"))
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[*].itemName", everyItem(not(org.hamcrest.Matchers.emptyOrNullString()))))
                .andExpect(jsonPath("$.totalWithoutVat").value(30.00))   // 2 x 10.00 + 10.00
                .andExpect(jsonPath("$.vat").value(1.65))                // 5.5 %
                .andExpect(jsonPath("$.discount").value(0.71))           // 2.25 % of 31.65
                .andExpect(jsonPath("$.total").value(30.94))
                .andExpect(jsonPath("$.deliveryAddress.street1").value("The User Boulevard"))
                .andExpect(jsonPath("$.creditCard.creditCardType").value("VISA"))
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(content().string(not(containsString("4111111111111111"))))
                .andReturn();
        String id = com.jayway.jsonpath.JsonPath.read(placed.getResponse().getContentAsString(), "$.orderId");
        assertThat(linesOf(id)).isEqualTo(2);
        // The columns hold what the JPA code would: the amount, the count, the card type's code.
        assertThat(jdbc.queryForObject("SELECT quantity FROM ps_order_line WHERE order_order_id = ? AND item_item_id = 1",
                Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT credit_card_type FROM ps_purchase_order WHERE order_id = ?",
                String.class, id)).isEqualTo("VISA");
        assertThat(jdbc.queryForObject("SELECT total FROM ps_purchase_order WHERE order_id = ?",
                java.math.BigDecimal.class, id)).isEqualByComparingTo("30.94");

        mvc.perform(get("/api/petstore/purchaseOrder/" + id).session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[*].quantity").value(org.hamcrest.Matchers.containsInAnyOrder(2, 1)))
                .andExpect(jsonPath("$.lines[*].subTotal").value(org.hamcrest.Matchers.containsInAnyOrder(20.0, 10.0)))
                .andExpect(jsonPath("$.deliveryAddress.city").value("San Francisco"));

        // A customer's search is narrowed to their own orders; asking for another's finds none.
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{}").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lines[0].itemName").exists())
                .andExpect(jsonPath("$.content[*].customerId", everyItem(is(2))));
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{\"customerId\":1}").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    /**
     * A page of orders with their lines is three statements, however many orders: no N+1. The
     * request makes one more before them: @signin(refresh=password) reads the signed-in customer again,
     * its role and its password's stamp in that one read.
     */
    @Test
    void aPageOfOrdersAndTheirLinesIsThreeStatements() throws Exception {
        MockHttpSession buyer = signUp("pager");
        for (int i = 0; i < 4; i++) placeOrder(buyer, "[{\"itemId\":3,\"quantity\":1},{\"itemId\":4,\"quantity\":" + (i + 1) + "}]");
        statements.sql.clear();
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{\"pageSize\":3}").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[*].lines", everyItem(hasSize(2))));
        assertThat(statements.sql).hasSize(4);
        assertThat(statements.sql.get(0)).contains("ps_customer").contains("customer_id = ?").doesNotContain("JOIN");
        List<String> page = statements.sql.subList(1, 4);
        assertThat(page.get(0)).contains("COUNT(*)").contains("ps_purchase_order");
        assertThat(page.get(2)).contains("ps_order_line").contains(" IN ");
        // The second page reads the rest.
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{\"pageSize\":3,\"pageNumber\":1}").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
        // Sorted by a column of the embedded delivery address and by Money, through the sort's column list.
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{\"sortCode\":\"deliveryAddress.city+,total-\"}").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(4)));
        mvc.perform(json(post("/api/petstore/purchaseOrder/search"), "{\"totalFrom\":40}").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].total", everyItem(org.hamcrest.Matchers.greaterThanOrEqualTo(40.0))));
    }

    @Test
    void anEmptyCartAMissingCardOrAnUnknownItemIsRefused() throws Exception {
        MockHttpSession user = signIn("user", "user");
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[]," + CARD + "}").session(user))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":1,\"quantity\":1}]}").session(user))
                .andExpect(status().isBadRequest());
        // A line's own @min(1), checked with the order it arrives in.
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":1,\"quantity\":0}]," + CARD + "}").session(user))
                .andExpect(status().isBadRequest());
        // The card's required number, checked inside the embedded value.
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":1,\"quantity\":1}],"
                        + "\"creditCard\":{\"creditCardType\":\"VISA\",\"creditCardExpDate\":\"12/30\"}}").session(user))
                .andExpect(status().isBadRequest());
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM ps_purchase_order", Long.class);
        mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":99999,\"quantity\":1}]," + CARD + "}").session(user))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("reference.OrderLine.item"))
                .andExpect(jsonPath("$.detail").value("Item 99999 does not exist"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ps_purchase_order", Long.class)).isEqualTo(before);
    }

    @Test
    void someoneElsesOrderIsNotThere() throws Exception {
        MockHttpSession user = signIn("user", "user");
        String id = placeOrder(user, "[{\"itemId\":5,\"quantity\":1}]");
        MockHttpSession other = signUp("vader");
        mvc.perform(get("/api/petstore/purchaseOrder/" + id).session(other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/petstore/purchaseOrder/" + id).session(user)).andExpect(status().isOk());
    }

    /** Deleting an order deletes its lines first; a customer with orders is still referenced (409). */
    @Test
    void anOrderIsDeletedWithItsLines() throws Exception {
        MockHttpSession buyer = signUp("deleter");
        String id = placeOrder(buyer, "[{\"itemId\":6,\"quantity\":1},{\"itemId\":7,\"quantity\":2}]");
        assertThat(linesOf(id)).isEqualTo(2);
        Long customerId = jdbc.queryForObject("SELECT customer_id FROM ps_customer WHERE login = 'deleter'", Long.class);
        // Only a cancelled order is deleted (states: delete).
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/cancel").session(buyer)).andExpect(status().isOk());

        MockHttpSession admin = signIn("admin", "admin");
        mvc.perform(delete("/api/petstore/customer/" + customerId).session(admin))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/petstore/purchaseOrder/" + id).session(admin))
                .andExpect(status().isOk());
        assertThat(linesOf(id)).isZero();
        mvc.perform(get("/api/petstore/purchaseOrder/" + id).session(admin)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/petstore/customer/" + customerId).session(admin))
                .andExpect(status().isOk());
    }

    String statusOf(String orderId) {
        return jdbc.queryForObject("SELECT status FROM ps_purchase_order WHERE order_id = ?", String.class, orderId);
    }

    java.sql.Timestamp shippedAtOf(String orderId) {
        return jdbc.queryForObject(
                "SELECT shipped_at FROM ps_purchase_order WHERE order_id = ?", java.sql.Timestamp.class, orderId);
    }

    /**
     * The order's lifecycle (states:), written in the layered CoreService (issue 320): ship is the administrator's
     * (an operation @access does not name), cancel the owner's; a move its state does not allow is 409 by the
     * lifecycle's code, and the stamp records when the order was shipped.
     */
    @Test
    void anOrderIsShippedOnceAndOnlyByTheShop() throws Exception {
        MockHttpSession buyer = signUp("shipper");
        String id = placeOrder(buyer, "[{\"itemId\":8,\"quantity\":1}]");
        assertThat(statusOf(id)).isEqualTo("PLC");
        assertThat(shippedAtOf(id)).isNull();

        // A visitor is asked to sign in; the customer may not ship their own order.
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/ship")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/ship").session(buyer)).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("PLC");

        MockHttpSession admin = signIn("admin", "admin");
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/ship").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHP"))
                .andExpect(jsonPath("$.shippedAt").exists());
        assertThat(statusOf(id)).isEqualTo("SHP");
        assertThat(shippedAtOf(id)).isNotNull();

        // Shipped is shipped: neither shipped again nor cancelled - 409, and the row stays.
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/ship").session(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("state.PurchaseOrder.status.ship"));
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/cancel").session(buyer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("state.PurchaseOrder.status.cancel"));
        assertThat(statusOf(id)).isEqualTo("SHP");
        // A shipped order is not deleted either (states: delete: CANCELLED).
        mvc.perform(delete("/api/petstore/purchaseOrder/" + id).session(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("state.PurchaseOrder.status.delete"));
        assertThat(linesOf(id)).isEqualTo(1);
    }

    /** The developer's hook (PurchaseOrderService.onShip) runs with the move: what it refuses is not saved. */
    @Test
    void theShopsOwnRuleRefusesAShipmentAndTheOrderStaysPlaced() throws Exception {
        MockHttpSession buyer = signUp("faraway");
        MvcResult placed = mvc.perform(json(post("/api/petstore/purchaseOrder"), "{\"lines\":[{\"itemId\":9,\"quantity\":1}],"
                                + "\"deliveryAddress\":{\"street1\":\"1 Nowhere\",\"city\":\"Atlantis\",\"zipcode\":\"00000\","
                                + "\"countryCode\":\"ZZ\"}," + CARD + "}")
                        .session(buyer))
                .andExpect(status().isOk())
                .andReturn();
        String id = com.jayway.jsonpath.JsonPath.read(placed.getResponse().getContentAsString(), "$.orderId");
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/ship").session(signIn("admin", "admin")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("not-shipped"))
                .andExpect(jsonPath("$.detail").value("The shop does not ship to ZZ"));
        assertThat(statusOf(id)).isEqualTo("PLC");
        assertThat(shippedAtOf(id)).isNull();
    }

    /**
     * The state and its stamp are the lifecycle's: an update that sends them changes neither, so no update skips a
     * move. A placed order is not deleted, by id or by key (POST /delete); cancelled by its owner, it is.
     */
    @Test
    void anUpdateDoesNotMoveTheStateAndOnlyACancelledOrderIsDeleted() throws Exception {
        MockHttpSession buyer = signUp("canceller");
        String id = placeOrder(buyer, "[{\"itemId\":10,\"quantity\":1}]");
        MockHttpSession admin = signIn("admin", "admin");
        Number version = com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/petstore/purchaseOrder/" + id).session(admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.version");
        mvc.perform(json(put("/api/petstore/purchaseOrder"), "{\"orderId\":\"" + id + "\",\"version\":" + version
                                + ",\"status\":\"CAN\",\"shippedAt\":\"2000-01-01T00:00:00Z\"}")
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLC"));
        assertThat(statusOf(id)).isEqualTo("PLC");
        assertThat(shippedAtOf(id)).isNull();

        mvc.perform(delete("/api/petstore/purchaseOrder/" + id).session(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("state.PurchaseOrder.status.delete"));
        mvc.perform(json(post("/api/petstore/purchaseOrder/delete"), "[{\"orderId\":\"" + id + "\"}]").session(admin))
                .andExpect(status().isConflict());
        assertThat(linesOf(id)).isEqualTo(1);

        // Another customer's order is not there for them (the owner, as for an update).
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/cancel").session(signUp("stranger")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/petstore/purchaseOrder/" + id + "/cancel").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAN"));
        mvc.perform(delete("/api/petstore/purchaseOrder/" + id).session(admin)).andExpect(status().isOk());
        assertThat(linesOf(id)).isZero();
    }

    @Test
    void aNewCustomerSignsUpAsAUserAndThePasswordIsNeverShown() throws Exception {
        MockHttpSession session = signUp("luke");
        mvc.perform(get("/api/petstore/customer/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value("luke"))
                .andExpect(jsonPath("$.role").value("U"))
                .andExpect(jsonPath("$.homeAddress.city").value("Mos Eisley"))
                .andExpect(jsonPath("$.password").doesNotExist());
        String stored = jdbc.queryForObject("SELECT password FROM ps_customer WHERE login = 'luke'", String.class);
        assertThat(stored).isNotEqualTo("force-1234");

        Long id = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/petstore/customer/me").session(session))
                .andReturn().getResponse().getContentAsString(), "$.customerId")).longValue();
        // An update keeps what it does not name - the embedded address too - and the role only an administrator sets.
        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"telephone\":\"+82 10 1234 5678\",\"role\":\"A\"}").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.telephone").value("+82 10 1234 5678"))
                .andExpect(jsonPath("$.homeAddress.street1").value("1 Main St"))
                .andExpect(jsonPath("$.role").value("U"));
        // A new address replaces the old one whole.
        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"homeAddress\":{\"street1\":\"2 Dune Sea\","
                        + "\"city\":\"Anchorhead\",\"zipcode\":\"54321\",\"countryCode\":\"US\"}}").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.homeAddress.city").value("Anchorhead"));
        assertThat(jdbc.queryForObject("SELECT city FROM ps_customer WHERE customer_id = ?", String.class, id))
                .isEqualTo("Anchorhead");
    }

    /**
     * {@code @signin(refresh=password)}, what refresh=request does: each request reads the signed-in customer again. A role the
     * administrator changes is the session's from the next request on, and a deleted customer's
     * session ends - neither waits for the next sign-in.
     */
    @Test
    void theSessionFollowsTheCustomersRow() throws Exception {
        MockHttpSession han = signUp("han");
        long id = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/petstore/customer/me").session(han))
                .andReturn().getResponse().getContentAsString(), "$.customerId")).longValue();
        mvc.perform(json(post("/api/petstore/customer/search"), "{}").session(han))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));

        MockHttpSession admin = signIn("admin", "admin");
        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"role\":\"A\"}").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("A"));
        // The same session, not signed in again: the administrator's search, every customer.
        mvc.perform(json(post("/api/petstore/customer/search"), "{}").session(han))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(org.hamcrest.Matchers.greaterThan(1)));

        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"role\":\"U\"}").session(admin))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/petstore/customer/search"), "{}").session(han))
                .andExpect(jsonPath("$.content", hasSize(1)));

        // Deleted: the session ends, so the next request is a visitor's.
        mvc.perform(delete("/api/petstore/customer/" + id).session(admin))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/petstore/customer/search"), "{}").session(han))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/petstore/customer/me").session(han))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/petstore/customer/me").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value("admin"));
    }

    long idOf(MockHttpSession session) throws Exception {
        return ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/petstore/customer/me").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.customerId")).longValue();
    }

    ResultActions telephone(MockHttpSession session, long id) throws Exception {
        return mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"telephone\":\"+1 555 0100\"}")
                .session(session));
    }

    /**
     * {@code @signin(refresh=password)}: a password change ends the sessions opened before it. The
     * session that changed its own keeps going; an administrator who changes it keeps theirs.
     */
    @Test
    void aPasswordChangeEndsTheSessionsOpenedBeforeIt() throws Exception {
        MockHttpSession changer = signUp("solo");
        MockHttpSession other = signIn("solo", "force-1234");
        long id = idOf(changer);
        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"password\":\"new-pass-1234\"}")
                        .session(changer))
                .andExpect(status().isOk());
        telephone(changer, id).andExpect(status().isOk());
        telephone(changer, id).andExpect(status().isOk());
        telephone(other, id).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/petstore/customer/me").session(other)).andExpect(status().isUnauthorized());

        MockHttpSession admin = signIn("admin", "admin");
        mvc.perform(json(put("/api/petstore/customer"), "{\"customerId\":" + id + ",\"password\":\"set-by-admin-1\"}")
                        .session(admin))
                .andExpect(status().isOk());
        telephone(changer, id).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/petstore/customer/me").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value("admin"));
        signIn("solo", "set-by-admin-1");
    }

    @Test
    void aSignUpWithoutOrWithAnInvalidAddressIsABadRequest() throws Exception {
        mvc.perform(json(post("/api/petstore/customer"),
                        "{\"login\":\"leia\",\"password\":\"p-1234\",\"firstName\":\"Leia\",\"lastName\":\"Organa\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/petstore/customer"), "{\"login\":\"leia\",\"password\":\"p\",\"firstName\":\"Leia\","
                        + "\"lastName\":\"Organa\",\"homeAddress\":{\"city\":\"Alderaan\",\"zipcode\":\"1\",\"countryCode\":\"US\"}}"))
                .andExpect(status().isBadRequest());
    }

    /** The same login twice is a conflict with a stored row: the unique index the schema declares. */
    @Test
    void aTakenLoginIsAConflict() throws Exception {
        signUp("obiwan");
        // The unique index refuses it; Spring's JDBC translator says so as a
        // DuplicateKeyException, which answers as JPA's integrity violation does.
        mvc.perform(json(post("/api/petstore/customer"), customer("obiwan")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("unique"))
                .andExpect(jsonPath("$.detail").value(not(containsString("INSERT"))));
    }

    /** A sort the API does not know is the caller's 400, and none of its text reaches the SQL. */
    @Test
    void aBadSearchIsABadRequest() throws Exception {
        mvc.perform(json(post("/api/petstore/item/search"), "{\"sortCode\":\"name; DROP TABLE ps_item+\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/petstore/item/search"), "{\"pageNumber\":-1}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ps_item", Long.class)).isEqualTo(32);
    }

    /**
     * A search sorts only by what its response shows: an order's response shows neither the card number
     * (@writeonly) nor the customer's password hash or e-mail, and a customer's no password - sorted by, their
     * order would be given away (and, among rows of one's own, the values). Refused before any SQL is prepared,
     * by sortCode and sortColumn alike; what the response shows still sorts.
     */
    @Test
    void aSortOnWhatTheResponseDoesNotShowIsRefused() throws Exception {
        MockHttpSession buyer = signUp("sorter");
        placeOrder(buyer, "[{\"itemId\":1,\"quantity\":1}]");
        placeOrder(buyer, "[{\"itemId\":2,\"quantity\":2}]");
        String orders = "/api/petstore/purchaseOrder/search";
        for (String body : new String[] {
                "{\"sortCode\":\"creditCard.creditCardNumber+\"}",
                "{\"sortCode\":\"total-,customer.password+\"}",
                "{\"sortCode\":\"customer.email+\"}",
                "{\"sortColumn\":\"creditCard.creditCardNumber\",\"sortAscending\":false}"}) {
            statements.sql.clear();
            mvc.perform(json(post(orders), body).session(buyer))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("no-such-property"))
                    .andExpect(jsonPath("$.detail").value(containsString("cannot be sorted by '")))
                    // The properties it may name are said, and no hidden one is among them.
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.matchesPattern(
                            "(?s).*sort by one of \\[(?![^\\]]*(password|creditCardNumber|email))[^\\]]*\\]")));
            assertThat(statements.sql).noneMatch(sql -> sql.contains("purchase_order"));
        }
        mvc.perform(json(post("/api/petstore/customer/search"), "{\"sortCode\":\"password+\"}").session(signIn("admin", "admin")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("no-such-property"));

        mvc.perform(json(post(orders), "{\"sortCode\":\"creditCard.creditCardType+,total-\"}").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].total").value(org.hamcrest.Matchers.greaterThan(20.0)));
        mvc.perform(json(post(orders), "{\"sortColumn\":\"orderDate\",\"sortAscending\":false}").session(buyer))
                .andExpect(status().isOk());
        mvc.perform(json(post("/api/petstore/customer/search"), "{\"sortCode\":\"lastName+,login-\"}").session(signIn("admin", "admin")))
                .andExpect(status().isOk());
    }
}
