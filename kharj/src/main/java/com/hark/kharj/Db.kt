package com.hark.kharj

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Expense(val id: Long, val date: Int, val item: String, val price: Long)
data class ItemSum(val item: String, val count: Int, val total: Long)

/** Everything stays on the phone, in one SQLite table. Dates are Jalali yyyymmdd ints. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "kharj.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE expense (id INTEGER PRIMARY KEY AUTOINCREMENT, date INTEGER NOT NULL, item TEXT NOT NULL, price INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX expense_date ON expense(date)")
        db.execSQL("CREATE INDEX expense_item ON expense(item)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun add(date: Int, item: String, price: Long) {
        writableDatabase.insert("expense", null, ContentValues().apply {
            put("date", date); put("item", item); put("price", price)
        })
    }

    fun update(id: Long, item: String, price: Long) {
        writableDatabase.update("expense", ContentValues().apply { put("item", item); put("price", price) }, "id=?", arrayOf(id.toString()))
    }

    fun delete(id: Long) { writableDatabase.delete("expense", "id=?", arrayOf(id.toString())) }

    fun onDay(date: Int): List<Expense> = list("SELECT id,date,item,price FROM expense WHERE date=? ORDER BY id", arrayOf(date.toString()))

    fun inRange(from: Int, to: Int, item: String?): List<Expense> =
        if (item == null) list("SELECT id,date,item,price FROM expense WHERE date BETWEEN ? AND ? ORDER BY date,id", arrayOf(from.toString(), to.toString()))
        else list("SELECT id,date,item,price FROM expense WHERE date BETWEEN ? AND ? AND item=? ORDER BY date,id", arrayOf(from.toString(), to.toString(), item))

    fun sumsByItem(from: Int, to: Int): List<ItemSum> {
        val out = ArrayList<ItemSum>()
        readableDatabase.rawQuery(
            "SELECT item, COUNT(*), SUM(price) FROM expense WHERE date BETWEEN ? AND ? GROUP BY item ORDER BY SUM(price) DESC",
            arrayOf(from.toString(), to.toString())
        ).use { c -> while (c.moveToNext()) out.add(ItemSum(c.getString(0), c.getInt(1), c.getLong(2))) }
        return out
    }

    fun itemNames(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT item FROM expense GROUP BY item ORDER BY COUNT(*) DESC", null)
            .use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    private fun list(sql: String, args: Array<String>): List<Expense> {
        val out = ArrayList<Expense>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out.add(Expense(c.getLong(0), c.getInt(1), c.getString(2), c.getLong(3)))
        }
        return out
    }
}
