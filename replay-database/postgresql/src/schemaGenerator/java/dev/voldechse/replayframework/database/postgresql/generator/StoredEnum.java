package dev.voldechse.replayframework.database.postgresql.generator;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.jooq.meta.jaxb.ForcedType;

/**
 * An enum of the API and the type of the database that holds its constants.
 *
 * @param type the enum
 * @param databaseType the name of the type
 * @param notStored constants that never reach the database
 */
record StoredEnum(Class<? extends Enum<?>> type, String databaseType, Set<String> notStored) {

    static StoredEnum of(Class<? extends Enum<?>> type, String databaseType, Enum<?>... notStored) {
        return new StoredEnum(type, databaseType,
                Arrays.stream(notStored).map(Enum::name).collect(Collectors.toSet()));
    }

    /** Gives every column of the type the enum of the API. */
    ForcedType forcedType() {
        return new ForcedType()
                .withUserType(type.getName())
                .withEnumConverter(true)
                .withIncludeTypes("(.*\\.)?" + databaseType);
    }

    /**
     * Makes sure that both sides have the same constants. jOOQ pairs them by
     * name when the plugin runs and reads one it does not know as null, and the
     * database refuses one it does not know. A rare constant, such as a failure
     * code, would get that far.
     */
    void requireSameConstants(Connection connection) throws SQLException {
        Set<String> expected = Arrays.stream(type.getEnumConstants())
                .map(Enum::name)
                .filter(name -> !notStored.contains(name))
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> found = labels(connection);
        if (!expected.equals(found)) {
            throw new IllegalStateException("%s has the constants %s, the type %s of the migrations has %s"
                    .formatted(type.getSimpleName(), expected, databaseType, found));
        }
    }

    private Set<String> labels(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select enumlabel from pg_enum join pg_type on pg_type.oid = enumtypid where typname = ?")) {
            statement.setString(1, databaseType);
            Set<String> labels = new TreeSet<>();
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    labels.add(result.getString(1));
                }
            }
            return labels;
        }
    }
}
