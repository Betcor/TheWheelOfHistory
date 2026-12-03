package kolo.engine.content.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import org.junit.jupiter.api.Test;

class VarRefTest {

    @Test
    void parsesAndResolvesPropertyChains() {
        VarRef ref = VarRef.parse("in", "$religion.holy_center.owner");

        assertThat(ref.root()).isEqualTo("religion");
        assertThat(ref.path()).containsExactly("holy_center", "owner");
        assertThat(ref.toString()).isEqualTo("$religion.holy_center.owner");
        assertThat(ref.resolve("in", Map.of("religion", VarType.RELIGION))).isEqualTo(VarType.COUNTRY);
    }

    @Test
    void rejectsMalformedRef() {
        for (String bad : List.of("religion", "$", "$Religion", "$religion.", "$religion..owner", "$religion.Bad")) {
            assertThatThrownBy(() -> VarRef.parse("ref", bad))
                    .as(bad)
                    .isInstanceOf(ValidationException.class)
                    .extracting("code")
                    .isEqualTo(ErrorCode.INVALID_TEMPLATE);
        }
    }

    @Test
    void rejectsUnknownRootOrProperty() {
        VarRef missingRoot = VarRef.parse("ref", "$attacker");
        assertThatThrownBy(() -> missingRoot.resolve("ref", Map.of("country", VarType.COUNTRY)))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);

        VarRef badProp = VarRef.parse("ref", "$religion.capital");
        assertThatThrownBy(() -> badProp.resolve("ref", Map.of("religion", VarType.RELIGION)))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
    }
}
