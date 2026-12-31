package com.jack.bytejudge.user.message.infrastructure.persistence.repository;

import com.jack.bytejudge.user.message.application.MessageQuery;
import com.jack.bytejudge.user.message.application.port.MessageRepository;
import com.jack.bytejudge.user.message.domain.ContestEvent;
import com.jack.bytejudge.user.message.domain.MessageNotFoundException;
import com.jack.bytejudge.user.message.domain.MessageRecord;
import com.jack.bytejudge.user.message.infrastructure.persistence.mapper.MessageMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class MybatisMessageRepository implements MessageRepository {
    private final MessageMapper mapper;

    public MybatisMessageRepository(MessageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean recipientExists(long recipientId) {
        return mapper.recipientExists(recipientId) != null;
    }

    @Override
    public void deliver(long recipientId, ContestEvent event, long contestId, long revision) {
        try {
            mapper.deliver(recipientId, event.name(), contestId, revision,
                    event.title(), event.summary(), event.targetPath(contestId));
        } catch (DuplicateKeyException duplicate) {
            // The unique row is also the dedup marker; a deleted row is never resurrected.
        } catch (org.apache.ibatis.exceptions.PersistenceException duplicate) {
            // A raw MyBatis SqlSessionFactory does not translate SQL errors into Spring's
            // DuplicateKeyException, so recognize the same unique-constraint violation here too.
            if (!isDuplicateKey(duplicate)) throw duplicate;
        }
    }

    private static boolean isDuplicateKey(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLIntegrityConstraintViolationException) return true;
            if (cause instanceof java.sql.SQLException sql
                    && ("23000".equals(sql.getSQLState()) || sql.getErrorCode() == 1062)) return true;
        }
        return false;
    }

    @Override
    public MessageRecord find(long recipientId, long id) {
        return MessageRecord.from(mapper.findVisible(recipientId, id));
    }

    @Override
    public long count(long recipientId, String status) {
        return mapper.count(recipientId, status);
    }

    @Override
    public List<MessageRecord> page(long recipientId, String status, int pageNum, int pageSize) {
        return mapper.page(recipientId, status, (long) (pageNum - 1) * pageSize, pageSize)
                .stream().map(MessageRecord::from).toList();
    }

    @Override
    public void markRead(long recipientId, long id) {
        if (mapper.markRead(recipientId, id) == 0) {
            throw new MessageNotFoundException();
        }
    }

    @Override
    public void delete(long recipientId, long id) {
        if (mapper.softDelete(recipientId, id) == 0) {
            throw new MessageNotFoundException();
        }
    }
}
