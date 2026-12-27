package com.logmate.entry;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Extends the small Repository interface, NOT JpaRepository, on purpose.
 *
 * JpaRepository would add findById(id), findAll(), deleteById(id)... for free, and they
 * ignore who owns the entry. One careless call would leak another person's diary.
 * Here such a call does not compile. Every search needs a userId.
 */
public interface EntryRepository extends Repository<Entry, Long> {

    Entry save(Entry entry);

    /** Takes an Entry, not an id, so the caller must first load it with findByIdAndUserId. */
    void delete(Entry entry);

    /**
     * One page of a user's entries, newest first. A null type or status means "any".
     *
     * The id is part of the order because many entries share a date. Without it, PostgreSQL may
     * return them in a different order each time, and an entry could show up on two pages or on none.
     *
     * Slice, not Page: it reads one extra row to see if there is more. Page would also count
     * all rows on every call.
     */
    @Query("""
            SELECT e FROM Entry e
            WHERE e.user.id = :userId
              AND (:type IS NULL OR e.type = :type)
              AND (:status IS NULL OR e.status = :status)
            ORDER BY e.entryDate DESC, e.id DESC""")
    Slice<Entry> findByUserId(Long userId, EntryType type, TaskStatus status, Pageable page);

    /** The newest entries that are not an open task. A null type means "any". Same order as above. */
    @Query("""
            SELECT e FROM Entry e
            WHERE e.user.id = :userId
              AND (:type IS NULL OR e.type = :type)
              AND (e.type <> com.logmate.entry.EntryType.TASK OR e.status = com.logmate.entry.TaskStatus.DONE)
            ORDER BY e.entryDate DESC, e.id DESC""")
    List<Entry> findActivityByUserId(Long userId, EntryType type, Pageable page);

    long countByUserId(Long userId);

    @Query("""
            SELECT new com.logmate.entry.TypeCount(e.type, e.status, COUNT(e)) FROM Entry e
            WHERE e.user.id = :userId GROUP BY e.type, e.status""")
    List<TypeCount> countByTypeForUserId(Long userId);

    /** Dates without entries are not in the answer. */
    @Query("""
            SELECT new com.logmate.entry.DayCount(e.entryDate, COUNT(e)) FROM Entry e
            WHERE e.user.id = :userId GROUP BY e.entryDate""")
    List<DayCount> countByDayForUserId(Long userId);

    // Look up by id AND owner, so one user can never touch another user's entry
    Optional<Entry> findByIdAndUserId(Long id, Long userId);
}
