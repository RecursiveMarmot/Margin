package com.recursivemarmot.margin

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

val Context.settings by preferencesDataStore("reader")

@Entity
data class Book(
    @PrimaryKey val id: String,
    val title: String,
    val type: String,
    val fileName: String,
    val added: Long = System.currentTimeMillis(),
    val opened: Long = 0,
    val page: Int = 0,
    val total: Int,
    val favorite: Boolean = false
)

@Entity(indices = [Index("book")])
data class Note(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val book: String,
    val title: String,
    val page: Int,
    val quote: String,
    val thought: String,
    val bookmark: Boolean,
    @ColumnInfo(defaultValue = "''") val citations: String = "",
    @ColumnInfo(defaultValue = "''") val regions: String = "",
    @ColumnInfo(defaultValue = "0") val marker: Int = 0,
    @ColumnInfo(defaultValue = "-1") val startOffset: Int = -1,
    val date: Long = System.currentTimeMillis()
)

@Dao
interface Catalog {
    @Query("SELECT * FROM Book ORDER BY opened DESC, added DESC")
    fun shelf(): Flow<List<Book>>

    @Query("SELECT * FROM Note ORDER BY date DESC")
    fun notes(): Flow<List<Note>>

    @Query("SELECT * FROM Book WHERE id=:id")
    suspend fun find(id: String): Book?

    @Query("UPDATE Book SET title=:title, fileName=:name WHERE id=:id AND title=:old")
    suspend fun renameBook(id:String,old:String,title:String,name:String):Int

    @Query("UPDATE Note SET title=:title WHERE book=:id AND title=:old")
    suspend fun renameNotes(id:String,old:String,title:String)

    @Transaction
    suspend fun repairEpub(book:Book,title:String) {
        if(renameBook(book.id,book.title,title,"$title.epub")==1)
            renameNotes(book.id,book.title,title)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(book: Book): Long

    @Query("UPDATE Book SET page=:page, opened=:time WHERE id=:id")
    suspend fun position(id: String, page: Int, time: Long)

    @Query("UPDATE Book SET favorite=1-favorite WHERE id=:id")
    suspend fun star(id: String)

    @Delete suspend fun remove(book: Book)
    @Upsert suspend fun save(note: Note)
    @Delete suspend fun remove(note: Note)
}

@Database(entities = [Book::class, Note::class], version = 5, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 4, to = 5)])
abstract class Library : RoomDatabase() {
    abstract fun catalog(): Catalog
}

// Leave retired data untouched on upgrades. New installs create only Book and Note.
val preserveReaderData = object : androidx.room.migration.Migration(3,4) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Unit
}
