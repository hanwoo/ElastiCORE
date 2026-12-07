package ddd;

import io.elasticore.sample.ddd.shop.domain.model.Customer;
import io.elasticore.sample.ddd.shop.domain.model.VipProfile;
import io.elasticore.sample.ddd.shop.domain.repository.CustomerRepositoryPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 407: VipProfile.customer is written @OneToOne(mappedBy="vipProfile").
 * It used to get a column of its own that nothing filled, so a profile saved
 * through its customer did not know its customer after a reload. It is the
 * inverse side now, read through shop_customer.vip_profile_profile_id.
 */
@SpringBootTest
class OneToOneMappedByTest {

    @Autowired private CustomerRepositoryPort customers;
    @Autowired private TransactionTemplate tx;
    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;

    @Test
    @DisplayName("a profile saved through its customer knows that customer after a reload")
    void theInverseSideIsReadThroughTheOwningSide() {
        Long[] ids = tx.execute(s -> {
            Customer customer = new Customer();
            customer.creation().setFirstName("Ada");
            customer.creation().setLastName("Lovelace");
            customer.creation().setEmail("ada.o2o@example.com");
            VipProfile profile = new VipProfile();
            profile.setTier("GOLD");
            customer.creation().setVipProfile(profile);
            Customer saved = customers.save(customer);
            return new Long[]{saved.getCustomerId(), saved.getVipProfile().getProfileId()};
        });

        try {
            Long owner = tx.execute(s -> {
                em.clear();
                VipProfile profile = em.find(VipProfile.class, ids[1]);
                return profile.getCustomer() == null ? null : profile.getCustomer().getCustomerId();
            });
            assertThat(owner).as("the inverse side is mapped by Customer.vipProfile").isEqualTo(ids[0]);
        } finally {
            // Other tests count every customer (HexagonalPortTest's report): leave none behind.
            tx.executeWithoutResult(s -> customers.findById(ids[0]).ifPresent(customers::delete));
        }
    }
}
