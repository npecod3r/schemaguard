package dev.portfolio.schemaguard;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Callable;

@Command(name = "schemaguard", mixinStandardHelpOptions = true, version = "SchemaGuard 0.1.0",
        description = "Find breaking changes between two OpenAPI 3 specifications.")
public class SchemaGuard implements Callable<Integer> {
    @Parameters(index = "0", description = "Baseline OpenAPI JSON/YAML file") Path baseline;
    @Parameters(index = "1", description = "Candidate OpenAPI JSON/YAML file") Path candidate;
    @Option(names = "--format", defaultValue = "text", description = "Report format: text or json") String format;

    enum Severity { BREAKING, WARNING }
    public record Change(Severity severity, String location, String message) {}

    @Override public Integer call() throws Exception {
        if (!Files.isRegularFile(baseline) || !Files.isRegularFile(candidate)) {
            System.err.println("Both specification paths must point to readable files.");
            return 2;
        }
        if (!Set.of("text", "json").contains(format.toLowerCase(Locale.ROOT))) {
            System.err.println("--format must be text or json");
            return 2;
        }
        OpenAPI oldApi = parse(baseline);
        OpenAPI newApi = parse(candidate);
        List<Change> changes = compare(oldApi, newApi);
        if (format.equalsIgnoreCase("json")) {
            System.out.println(new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(changes));
        } else if (changes.isEmpty()) {
            System.out.println("No breaking changes found.");
        } else {
            for (Change change : changes) System.out.printf("[%s] %s — %s%n", change.severity(), change.location(), change.message());
            System.out.printf("%d change(s), %d breaking.%n", changes.size(), changes.stream().filter(c -> c.severity() == Severity.BREAKING).count());
        }
        return changes.stream().anyMatch(change -> change.severity() == Severity.BREAKING) ? 1 : 0;
    }

    static OpenAPI parse(Path file) {
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        SwaggerParseResult result = new OpenAPIV3Parser().readLocation(file.toAbsolutePath().toString(), null, options);
        if (result == null || result.getOpenAPI() == null) {
            String details = result == null ? "No parser result" : String.join("; ", result.getMessages());
            throw new IllegalArgumentException("Cannot parse " + file + ": " + details);
        }
        return result.getOpenAPI();
    }

    static List<Change> compare(OpenAPI before, OpenAPI after) {
        List<Change> changes = new ArrayList<>();
        Map<String, PathItem> oldPaths = safe(before.getPaths());
        Map<String, PathItem> newPaths = safe(after.getPaths());
        for (var entry : oldPaths.entrySet()) {
            String path = entry.getKey();
            PathItem newItem = newPaths.get(path);
            if (newItem == null) {
                changes.add(new Change(Severity.BREAKING, path, "Endpoint was removed"));
                continue;
            }
            Map<PathItem.HttpMethod, Operation> oldOps = safe(entry.getValue().readOperationsMap());
            Map<PathItem.HttpMethod, Operation> newOps = safe(newItem.readOperationsMap());
            for (var operation : oldOps.entrySet()) {
                String location = operation.getKey().name() + " " + path;
                Operation next = newOps.get(operation.getKey());
                if (next == null) {
                    changes.add(new Change(Severity.BREAKING, location, "Operation was removed"));
                    continue;
                }
                compareParameters(operation.getValue(), next, location, changes);
                compareResponses(operation.getValue(), next, location, changes);
                compareRequestBody(operation.getValue(), next, location, changes);
            }
        }
        changes.sort(Comparator.comparing((Change c) -> c.severity().ordinal()).thenComparing(Change::location));
        return changes;
    }

    private static void compareParameters(Operation oldOp, Operation newOp, String location, List<Change> changes) {
        Map<String, Parameter> oldParams = parameters(oldOp);
        Map<String, Parameter> newParams = parameters(newOp);
        for (var entry : oldParams.entrySet()) {
            Parameter next = newParams.get(entry.getKey());
            String at = location + " parameter " + entry.getKey();
            if (next == null) changes.add(new Change(Severity.BREAKING, at, "Parameter was removed"));
            else if (Boolean.TRUE.equals(next.getRequired()) && !Boolean.TRUE.equals(entry.getValue().getRequired()))
                changes.add(new Change(Severity.BREAKING, at, "Parameter became required"));
            else if (!Objects.equals(type(entry.getValue().getSchema()), type(next.getSchema())))
                changes.add(new Change(Severity.BREAKING, at, "Parameter type changed"));
        }
        for (var entry : newParams.entrySet()) {
            if (!oldParams.containsKey(entry.getKey()) && Boolean.TRUE.equals(entry.getValue().getRequired()))
                changes.add(new Change(Severity.BREAKING, location + " parameter " + entry.getKey(), "New required parameter was added"));
        }
    }

    private static Map<String, Parameter> parameters(Operation operation) {
        Map<String, Parameter> result = new TreeMap<>();
        if (operation.getParameters() != null) for (Parameter p : operation.getParameters()) result.put(p.getIn() + ":" + p.getName(), p);
        return result;
    }

    private static void compareResponses(Operation oldOp, Operation newOp, String location, List<Change> changes) {
        Map<String, ApiResponse> oldResponses = safe(oldOp.getResponses());
        Map<String, ApiResponse> newResponses = safe(newOp.getResponses());
        for (String code : oldResponses.keySet()) {
            ApiResponse next = newResponses.get(code);
            if (next == null) {
                changes.add(new Change(Severity.BREAKING, location + " response " + code, "Response was removed"));
                continue;
            }
            Map<String, Schema> oldSchemas = schemas(oldResponses.get(code).getContent());
            Map<String, Schema> newSchemas = schemas(next.getContent());
            for (var schema : oldSchemas.entrySet()) {
                Schema newSchema = newSchemas.get(schema.getKey());
                if (newSchema == null) changes.add(new Change(Severity.BREAKING, location + " response " + code, "Content type " + schema.getKey() + " was removed"));
                else compareSchema(schema.getValue(), newSchema, location + " response " + code + " " + schema.getKey(), changes);
            }
        }
    }

    private static void compareRequestBody(Operation oldOp, Operation newOp, String location, List<Change> changes) {
        if (oldOp.getRequestBody() == null) return;
        if (newOp.getRequestBody() == null) {
            changes.add(new Change(Severity.BREAKING, location, "Request body was removed"));
            return;
        }
        Map<String, Schema> oldSchemas = schemas(oldOp.getRequestBody().getContent());
        Map<String, Schema> newSchemas = schemas(newOp.getRequestBody().getContent());
        for (var schema : oldSchemas.entrySet()) {
            Schema next = newSchemas.get(schema.getKey());
            if (next == null) changes.add(new Change(Severity.BREAKING, location + " request body", "Content type " + schema.getKey() + " was removed"));
            else compareSchema(schema.getValue(), next, location + " request body " + schema.getKey(), changes);
        }
    }

    private static Map<String, Schema> schemas(Content content) {
        Map<String, Schema> result = new TreeMap<>();
        if (content != null) content.forEach((type, media) -> result.put(type, media.getSchema()));
        return result;
    }

    private static void compareSchema(Schema oldSchema, Schema newSchema, String location, List<Change> changes) {
        if (oldSchema == null || newSchema == null) return;
        if (!Objects.equals(type(oldSchema), type(newSchema))) changes.add(new Change(Severity.BREAKING, location, "Schema type changed"));
        Map<String, Schema> oldProperties = safe(oldSchema.getProperties());
        Map<String, Schema> newProperties = safe(newSchema.getProperties());
        Set<String> oldRequired = oldSchema.getRequired() == null ? Set.of() : new HashSet<>(oldSchema.getRequired());
        Set<String> newRequired = newSchema.getRequired() == null ? Set.of() : new HashSet<>(newSchema.getRequired());
        for (String property : oldProperties.keySet()) {
            if (newProperties.containsKey(property) && !Objects.equals(type(oldProperties.get(property)), type(newProperties.get(property))))
                changes.add(new Change(Severity.BREAKING, location + "." + property, "Property type changed"));
        }
        Set<String> removedProperties = new HashSet<>(oldProperties.keySet());
        removedProperties.removeAll(newProperties.keySet());
        for (String removed : removedProperties)
            changes.add(new Change(Severity.BREAKING, location + "." + removed, "Property was removed"));
        for (String required : newRequired) if (!oldRequired.contains(required))
            changes.add(new Change(Severity.BREAKING, location + "." + required, "Property became required"));
    }

    private static String type(Schema schema) { return schema == null ? null : schema.getType(); }
    private static <K, V> Map<K, V> safe(Map<K, V> map) { return map == null ? Map.of() : map; }

    public static void main(String[] args) {
        int exit;
        try { exit = new CommandLine(new SchemaGuard()).execute(args); }
        catch (IllegalArgumentException error) { System.err.println(error.getMessage()); exit = 2; }
        System.exit(exit);
    }
}
