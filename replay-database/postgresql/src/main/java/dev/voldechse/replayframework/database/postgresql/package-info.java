/**
 * The replay catalog in PostgreSQL.
 *
 * <p>Flyway migrations are the only description of the schema. The build
 * generates the package {@code schema} from them, so jOOQ lets the compiler
 * check every statement. The packages follow what they are about:
 * {@code catalog}, {@code metadata} and {@code lease} implement one port of the
 * core each, on the transactions of {@code connection}.</p>
 */
package dev.voldechse.replayframework.database.postgresql;
