package com.apple.android.music

import io.github.currencortex.music.data.effects.KugouCreativeCoreMaterial
import io.github.currencortex.music.data.effects.KugouCreativeCoreParser
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Account-bound official CreativeCore catalog adapter, matching the existing built-ins.
 * Requiring the real membership is independent of whether bytes are cached. */
internal object OfficialKugouPresets {
    private data class Item(val id:String,val version:String,val name:String, val privilege:Int, val urls:List<String>, val digest:String?)
    private fun parse(root:JSONObject):List<Item> {
        val data=root.optJSONObject("data") ?: root
        val list=sequenceOf("info","lists","list","sound_list").mapNotNull { data.optJSONArray(it) }.firstOrNull()
            ?: return emptyList()
        return (0 until minOf(list.length(),100)).mapNotNull { i ->
            val outer=list.optJSONObject(i) ?: return@mapNotNull null
            val inner=outer.optJSONObject("sound") ?: outer
            fun text(vararg keys:String):String=keys.asSequence().flatMap { k ->
                sequenceOf(inner.optString(k),outer.optString(k))
            }.firstOrNull { it.isNotBlank() && it!="null" }.orEmpty()
            val name=text("name","sound_name","title")
            val urls=listOf(text("xml"),text("xml_bk")).filter { it.isNotBlank() }.distinct()
            val hash=text("xml_sha256","xml_md5","xml_hash").takeIf { it.matches(Regex("[a-fA-F0-9]{32}|[a-fA-F0-9]{64}")) }
            if(name.isBlank() || urls.isEmpty()) null else Item(text("id","sound_id").ifBlank{name},text("ver"),name,maxOf(inner.optInt("privilege"),outer.optInt("privilege")),urls,hash)
        }
    }
    private fun normalized(name:String)=name.filterNot { it.isWhitespace() }.lowercase(java.util.Locale.ROOT)

    suspend fun creativeCore(dir:File, session:String, query:String, privilege:Int):KugouCreativeCoreMaterial =
        withContext(Dispatchers.IO) {
            val wanted=normalized(query)
            val catalog=try { parse(KugouAccountAdapter.effectCatalog(session)) }
                catch(c:CancellationException){throw c}
                catch(e:Exception){RuntimeLog.error("audiofx.catalog","list unavailable",e);emptyList()}
            val item=catalog.firstOrNull { normalized(it.name)==wanted }
                ?: parse(KugouAccountAdapter.effectCatalog(session,query)).firstOrNull { normalized(it.name)==wanted }
                ?: throw IOException("官方目录未返回匹配的 $query 配置")
            require(item.privilege in 0..2) { "不支持的会员权益类型" }
            KugouAccountAdapter.effectExpiry(session,maxOf(privilege,item.privilege))
            val file=OfficialEffectCache.catalogPreset(dir,item.urls,item.digest,"${item.id}:${item.version}") { candidate ->
                KugouCreativeCoreParser.parseXmlOrZip(candidate.readBytes())
            }
            KugouCreativeCoreParser.parseXmlOrZip(file.readBytes())
        }
}
