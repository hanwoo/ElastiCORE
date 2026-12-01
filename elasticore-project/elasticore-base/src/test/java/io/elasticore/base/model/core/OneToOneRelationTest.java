package io.elasticore.base.model.core;

import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.relation.ModelRelationship;
import io.elasticore.base.model.relation.RelationType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RelationType.ONE_TO_ONE was named "ontToOne", so the relation model
 * (AbstractDataModel.setRelationship) asked a field for @ontToOne and never
 * found the @OneToOne it was written with.
 */
public class OneToOneRelationTest {

    private static final String DOMAIN = "onetoonetest";

    @AfterEach
    void clear() {
        RelationshipManager.clear(DOMAIN);
    }

    @Test
    public void theNameOfEachFieldRelationIsTheWordTheLoaderStores() {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        fields.put("profile", "Profile @OneToOne");
        fields.put("orders", "List<Order> @OneToMany(mappedBy=\"user\")");
        fields.put("team", "Team @ManyToOne");
        fields.put("roles", "List<Role> @ManyToMany");
        List<Field> items = new Probe().parse(fields, "User").getItemList();

        assertTrue(items.get(0).hasAnnotation(RelationType.ONE_TO_ONE.getName()), RelationType.ONE_TO_ONE.getName());
        assertTrue(items.get(1).hasAnnotation(RelationType.ONE_TO_MANY.getName()));
        assertTrue(items.get(2).hasAnnotation(RelationType.MANY_TO_ONE.getName()));
        assertTrue(items.get(3).hasAnnotation(RelationType.MANY_TO_MANY.getName()));
    }

    /**
     * The relation model records a @OneToOne as one-to-one, one way. Before the fix the
     * @OneToOne branch was skipped and the edge came from the fallback for a field of a
     * non-value type; the edge is the same, which is why nothing generated changed.
     */
    @Test
    public void anEntityWithOneToOneHasOneOneToOneRelationship() {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        fields.put("id", "long @id");
        fields.put("profile", "Profile @OneToOne @cascade(ALL)");
        Entity.create(DOMAIN, "User", null, new Probe().parse(fields, "User"));

        List<String> edges = new ArrayList<String>();
        for (ModelRelationship r : RelationshipManager.getInstance(DOMAIN).findByFromName("User")) {
            edges.add(r.getFromName() + " " + r.getRelationType() + " " + r.getToName() + " " + r.getRelationName());
        }
        assertEquals(java.util.Collections.singletonList("User ONE_TO_ONE Profile profile"), edges);
    }

    private static final class Probe extends AbstractModelLoader {
        io.elasticore.base.model.core.Items<Field> parse(Map<String, String> fields, String entity) {
            setModelLoaderContext(ModelLoaderContext.createForRuntime(DOMAIN, "."));
            return parseField(fields, entity);
        }
    }
}
