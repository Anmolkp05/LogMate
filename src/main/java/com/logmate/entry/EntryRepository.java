package com.logmate.entry;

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

    List<Entry> findByUserIdOrderByEntryDateDescIdDesc(Long userId);

    List<Entry> findByUserIdAndTypeOrderByEntryDateDescIdDesc(Long userId, EntryType type);

    List<Entry> findByUserIdAndIsPublicTrueOrderByEntryDateDescIdDesc(Long userId);

    List<Entry> findByUserIdAndTypeAndIsPublicTrueOrderByEntryDateDescIdDesc(Long userId, EntryType type);

    // Look up by id AND owner, so one user can never touch another user's entry
    Optional<Entry> findByIdAndUserId(Long id, Long userId);
}
