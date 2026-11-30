package estate.core;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static estate.core.CoreController.*;

@Repository
class EstateRepository {
    private final JdbcClient db;

    EstateRepository(JdbcClient db) { this.db = db; }

    List<Property> listProperties(long agent) {
        return db.sql("""
            SELECT id, address, client_full_name, client_phone, comment
            FROM properties WHERE agent_id = ? ORDER BY id DESC
            """).param(agent).query(Property.class).list();
    }

    void createProperty(long agent, PropertyInput p) {
        db.sql("""
            INSERT INTO properties (agent_id, address, client_full_name, client_phone, comment)
            VALUES (?, ?, ?, ?, ?)
            """).params(agent, p.address(), p.clientFullName(), p.clientPhone(), p.comment()).update();
    }

    void updateProperty(long agent, long id, PropertyInput p) {
        requireChanged(db.sql("""
            UPDATE properties SET address = ?, client_full_name = ?, client_phone = ?, comment = ?
            WHERE agent_id = ? AND id = ?
            """).params(p.address(), p.clientFullName(), p.clientPhone(), p.comment(), agent, id).update());
    }

    void deleteProperty(long agent, long id) {
        requireChanged(db.sql("DELETE FROM properties WHERE agent_id = ? AND id = ?").params(agent, id).update());
    }
    List<Deal> listDeals(long agent) {
        return db.sql("""
            SELECT id, property_id, deal_date, commission_amount, client_full_name, client_phone, comment
            FROM deals WHERE agent_id = ? ORDER BY deal_date DESC, id DESC
            """).param(agent).query(Deal.class).list();
    }

    void createDeal(long agent, DealInput d) {
        requireChanged(db.sql("""
            INSERT INTO deals (agent_id, property_id, deal_date, commission_amount, client_full_name, client_phone, comment)
            SELECT agent_id, id, ?, ?, ?, ?, ? FROM properties WHERE agent_id = ? AND id = ?
            """).params(d.date(), d.commissionAmount(), d.clientFullName(), d.clientPhone(), d.comment(),
                        agent, d.propertyId()).update());
    }

    void updateDeal(long agent, long id, DealInput d) {
        requireChanged(db.sql("""
            UPDATE deals SET property_id = ?, deal_date = ?, commission_amount = ?,
                             client_full_name = ?, client_phone = ?, comment = ?
            WHERE agent_id = ? AND id = ?
              AND EXISTS (SELECT 1 FROM properties WHERE agent_id = ? AND id = ?)
            """).params(d.propertyId(), d.date(), d.commissionAmount(), d.clientFullName(), d.clientPhone(),
                        d.comment(), agent, id, agent, d.propertyId()).update());
    }

    void deleteDeal(long agent, long id) {
        requireChanged(db.sql("DELETE FROM deals WHERE agent_id = ? AND id = ?").params(agent, id).update());
    }

    Metrics metrics(long agent) {
        LocalDate start = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        return db.sql("""
            SELECT (SELECT COUNT(*) FROM properties WHERE agent_id = :agent) AS properties,
                   COUNT(*) AS deals, COALESCE(SUM(commission_amount), 0) AS commission,
                   COUNT(CASE WHEN deal_date >= :start AND deal_date < :end THEN 1 END) AS month_deals
            FROM deals WHERE agent_id = :agent
            """).param("agent", agent).param("start", start).param("end", start.plusMonths(1))
                .query(Metrics.class).single();
    }
    private void requireChanged(int count) {
        if (count == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Запись или выбранный объект не найдены");
        }
    }

}
