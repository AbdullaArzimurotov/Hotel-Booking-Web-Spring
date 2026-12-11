package ru.hotel.booking;

import static ru.hotel.web.HotelException.missing;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Очередь и завершение заданий на уборку. */
@Service
public class CleaningService {
    private final JdbcClient jdbc;

    public CleaningService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Task(long id, String roomNumber, OffsetDateTime createdAt, String operationalStatus) { }
    public record CompletedTask(long id, String roomNumber, OffsetDateTime completedAt) { }

    public List<Task> pending() {
        return jdbc.sql("select * from v_cleaning_queue order by created_at,id").query(Task.class).list();
    }

    public List<CompletedTask> completedBy(long employee) {
        return jdbc.sql("""
                select t.id,r.number as room_number,t.completed_at
                from cleaning_tasks t join rooms r on r.id=t.room_id
                where t.assignee_id=? and t.status='DONE' order by t.completed_at desc,t.id desc limit 50
                """).param(employee).query(CompletedTask.class).list();
    }

    @Transactional
    public void complete(long task, long employee) {
        String state = jdbc.sql("select status from cleaning_tasks where id=? for update").param(task)
                .query(String.class).optional().orElseThrow(() -> missing("Задание не найдено."));
        if (state.equals("PENDING")) {
            jdbc.sql("update cleaning_tasks set assignee_id=?,status='DONE' where id=?")
                    .params(employee, task).update();
        }
    }
}
