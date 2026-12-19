package dev.portfolio.schemaguard;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SchemaGuardTest {
    @Test
    void detectsTypeChangeRemovedPropertyAndNewRequiredField() {
        OpenAPI before = parse("""
                openapi: 3.0.3
                info: {title: Parcel API, version: '1'}
                paths:
                  /parcels:
                    get:
                      responses:
                        '200':
                          description: Parcel
                          content:
                            application/json:
                              schema:
                                type: object
                                properties:
                                  id: {type: string}
                                  eta: {type: string}
                                  legacy: {type: string}
                """);
        OpenAPI after = parse("""
                openapi: 3.0.3
                info: {title: Parcel API, version: '2'}
                paths:
                  /parcels:
                    get:
                      responses:
                        '200':
                          description: Parcel
                          content:
                            application/json:
                              schema:
                                type: object
                                required: [id, eta]
                                properties:
                                  id: {type: integer}
                                  status: {type: string}
                                  eta: {type: string}
                """);

        var changes = SchemaGuard.compare(before, after);

        assertThat(changes).extracting(SchemaGuard.Change::message)
                .contains("Property type changed", "Property was removed", "Property became required");
    }

    private OpenAPI parse(String yaml) {
        return new OpenAPIV3Parser().readContents(yaml, null, new ParseOptions()).getOpenAPI();
    }

    @Test
    void suppliedExamplesParseAsOpenApi() {
        assertThat(SchemaGuard.parse(Path.of("examples/v1.yaml")).getPaths()).containsKey("/parcels/{id}");
        assertThat(SchemaGuard.parse(Path.of("examples/v2-breaking.yaml")).getPaths()).containsKey("/parcels/{id}");
    }
}
