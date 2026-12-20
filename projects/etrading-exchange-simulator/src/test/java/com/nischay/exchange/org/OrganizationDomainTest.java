package com.nischay.exchange.org;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.org.ClientBrokerRelationship.RelationshipStatus;
import com.nischay.exchange.org.Desk.DeskType;
import com.nischay.exchange.org.TradingAccount.TradingAccountType;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class OrganizationDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");

    @Test
    void rejectsInvalidOrganizationFields() {
        assertThatThrownBy(() -> new Organization("bad lowercase", "Bad", OrganizationType.BUY_SIDE, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Organization("ORG-1", "   ", OrganizationType.BUY_SIDE, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Organization("ORG-1", "Valid", null, true, NOW, NOW))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsInvalidDeskAndTradingAccountFields() {
        assertThatThrownBy(() -> new Desk("bad!", "ORG-1", "C", "Name", DeskType.EXECUTION, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TradingAccount("ACCT-1", "bad org", "C", "Name", TradingAccountType.CLIENT_FUND, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsSelfReferentialClientBrokerRelationship() {
        assertThatThrownBy(() -> new ClientBrokerRelationship(
                "CBR-SELF", "ORG-AM-NORTH", "ORG-AM-NORTH",
                RelationshipStatus.ACTIVE, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("differ");
        ClientBrokerRelationship valid = new ClientBrokerRelationship(
                "CBR-OK", "ORG-AM-NORTH", "ORG-BD-APEX",
                RelationshipStatus.ACTIVE, true, NOW, NOW);
        assertThat(valid.clientOrgId()).isEqualTo("ORG-AM-NORTH");
        assertThat(valid.brokerOrgId()).isEqualTo("ORG-BD-APEX");
    }
}
