/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package `in`.arunkumarsampath.diskcache

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Parcel
import android.os.Parcelable
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.os.ParcelCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import java.security.MessageDigest

/**
 * Cache implementation to store [Parcelable] objects.
 *
 * Implementation modified from https://gist.github.com/VladSumtsov/c4af1f4b8fe5099ca809
 *
 * @param T Parcelable type.
 * @param itemClass the class of the cached values; reads check each value against it and load it
 * with its class loader.
 */
class ParcelDiskCache<T : Parcelable> private constructor(
  context: Context,
  private val itemClass: Class<T>,
  name: String,
  private val maxSize: Long,
) : DiskCache<T> {

  private val classLoader: ClassLoader? = itemClass.classLoader
  private val storeExecutor: Executor = Executors.newSingleThreadExecutor()
  private val dir = File(context.externalCacheDir ?: context.cacheDir, name)
  private val version = getVersionCode(context) + Build.VERSION.SDK_INT

  /**
   * Every read and write holds the read side; [clear] holds the write side while it deletes the
   * cache and opens it again, so no operation meets the closed instance.
   */
  private val lock = ReentrantReadWriteLock()

  @Volatile
  private var cache: DiskLruCache = DiskLruCache.open(dir, version, 1, maxSize)
  private var saveInUI = true

  override fun set(key: String, value: T): T {
    val validKey = validateKey(key)
    val parcel = Parcel.obtain()
    parcel.writeString(PARCELABLE)
    parcel.writeParcelable(value, 0)
    store(parcel, validKey)
    return value
  }

  fun set(key: String, values: List<T>) {
    val validKey = validateKey(key)
    val parcel = Parcel.obtain()
    parcel.writeString(LIST)
    parcel.writeList(values)
    store(parcel, validKey)
  }

  private fun store(parcel: Parcel, key: String) {
    if (saveInUI) {
      lock.read { saveValue(cache, parcel, key) }
    } else {
      storeExecutor.execute { lock.read { saveValue(cache, parcel, key) } }
    }
  }

  override fun get(key: String): T? {
    val parcel = getParcel(validateKey(key)) ?: return null
    try {
      val type = parcel.readString()
      if (type != null && type != PARCELABLE) {
        throw IllegalAccessError("Parcel doesn't contain parcelable data")
      }
      return ParcelCompat.readParcelable(parcel, classLoader, itemClass)
    } catch (e: Exception) {
      e.printStackTrace()
    } finally {
      parcel.recycle()
    }
    return null
  }

  private fun getParcel(key: String): Parcel? {
    var value: ByteArray? = null
    var snapshot: DiskLruCache.Snapshot? = null
    lock.read {
      try {
        snapshot = cache[key] ?: return null
        value = getBytesFromStream(snapshot.getInputStream(0))
      } catch (e: IOException) {
        e.printStackTrace()
      } finally {
        snapshot?.close()
      }
    }
    val parcel = Parcel.obtain()
    if (value != null) {
      parcel.unmarshall(value, 0, value.size)
      parcel.setDataPosition(0)
    }
    return parcel
  }

  /**
   * The file key of [key]: the lowercase hex SHA-256 of the trimmed key. Two different keys (for
   * example two links that differ only in letter case or in punctuation) never share a file. The
   * cache folder version changes with each release, so entries written with the older keys are not
   * read.
   */
  private fun validateKey(key: String): String = cacheKey(key)

  fun getList(key: String): List<T> {
    val res = ArrayList<T>()
    val parcel = getParcel(validateKey(key)) ?: return res
    try {
      val type = parcel.readString() ?: return res
      if (type == PARCELABLE) {
        throw IllegalAccessError("Get not a list data with get method")
      }
      if (type != LIST) {
        throw IllegalAccessError("Parcel doesn't contain list data")
      }
      val read = ArrayList<T>()
      ParcelCompat.readList(parcel, read, classLoader, itemClass)
      // Before Android 13 the platform list read does not check the class of each value, so the
      // check is made here: a list that holds another class reads as empty on every release.
      if (read.all { itemClass.isInstance(it) }) res.addAll(read)
    } catch (e: Exception) {
      res.clear()
      e.printStackTrace()
    } finally {
      parcel.recycle()
    }
    return res
  }

  override fun remove(key: String): Boolean {
    try {
      return lock.read { cache.remove(validateKey(key)) }
    } catch (e: IOException) {
      e.printStackTrace()
    }
    return false
  }

  /**
   * Deletes every entry and the folder, then opens the cache again in the same folder with the same
   * version and size, so this instance stores and reads again afterwards.
   *
   * @throws IOException when the folder could not be deleted or the cache not opened again; the
   * reopen is still tried after a failed delete.
   */
  @Throws(IOException::class)
  override fun clear() {
    lock.write {
      val deleteFailure = try {
        cache.delete()
        null
      } catch (e: IOException) {
        e
      }
      cache = DiskLruCache.open(dir, version, 1, maxSize)
      if (deleteFailure != null) throw deleteFailure
    }
  }

  override fun exists(key: String): Boolean {
    var snapshot: DiskLruCache.Snapshot? = null
    try {
      snapshot = lock.read { cache[validateKey(key)] }
      return snapshot != null && snapshot.getLength(0) > 0
    } catch (e: IOException) {
      e.printStackTrace()
    } finally {
      snapshot?.close()
    }
    return false
  }

  override fun close() {
    try {
      lock.write { cache.close() }
    } catch (e: IOException) {
      e.printStackTrace()
    }
  }

  fun shouldSaveInUI() {
    saveInUI = true
  }

  companion object {
    private const val LIST = "list"
    private const val PARCELABLE = "parcelable"

    /** Lowercase hex SHA-256 of the trimmed [key]; 64 characters, valid as a cache file key. */
    @JvmStatic
    fun cacheKey(key: String): String {
      val digest = MessageDigest.getInstance("SHA-256").digest(key.trim().toByteArray(Charsets.UTF_8))
      val out = StringBuilder(digest.size * 2)
      for (byte in digest) {
        val value = byte.toInt() and 0xff
        out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
      }
      return out.toString()
    }

    private const val HEX = "0123456789abcdef"

    @JvmStatic
    @Throws(IOException::class)
    fun <T : Parcelable> open(
      context: Context,
      itemClass: Class<T>,
      name: String,
      maxSize: Long,
    ): ParcelDiskCache<T> = ParcelDiskCache(context, itemClass, name, maxSize)

    private fun saveValue(cache: DiskLruCache, value: Parcel, key: String) {
      val lowerKey = key.lowercase()
      try {
        val skey = lowerKey.intern()
        synchronized(skey) {
          val editor = cache.edit(lowerKey) ?: return
          writeBytesToStream(editor.newOutputStream(0), value.marshall())
          editor.commit()
        }
      } catch (e: IOException) {
        e.printStackTrace()
      } finally {
        value.recycle()
      }
    }

    @Throws(IOException::class)
    private fun getBytesFromStream(input: InputStream): ByteArray {
      val buffer = ByteArrayOutputStream()
      try {
        input.copyTo(buffer, 1024)
        buffer.flush()
        return buffer.toByteArray()
      } finally {
        input.close()
        buffer.close()
      }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun writeBytesToStream(outputStream: OutputStream, bytes: ByteArray) {
      outputStream.write(bytes)
      outputStream.flush()
      outputStream.close()
    }

    /**
     * The app's version code: the low 32 bits of the long version code, which equal the plain
     * version code while the app sets no major version, so caches of earlier releases still open.
     */
    @JvmStatic
    fun getVersionCode(context: Context): Int {
      var result = 0
      try {
        val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        result = PackageInfoCompat.getLongVersionCode(pInfo).toInt()
      } catch (e: PackageManager.NameNotFoundException) {
        e.printStackTrace()
      }
      return result
    }
  }
}
