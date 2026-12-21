package org.trailbridge
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import java.io.*
import java.util.UUID
class LibraryArchiveTest {
 @get:Rule val folder=TemporaryFolder()
 private val gpx="""<gpx version="1.1"><trk><name>Test</name><trkseg><trkpt lat="34.9" lon="32.8"/><trkpt lat="35.0" lon="32.9"/></trkseg></trk></gpx>"""
 private fun fixture():Pair<File,List<ArchiveItem>> {
  val root=folder.newFolder()
  val route=File(root,"sample.gpx").apply{writeText(gpx)}
  val items=mutableListOf(ArchiveItem(route,"Тест GPX"))
  val env=System.getenv("TRAIL_TEST_DIR")
  if(!env.isNullOrBlank()){
   val source=File(env,"monaco.map"); assertTrue(source.isFile)
   val map=File(root,"${UUID.randomUUID()}.map");source.copyTo(map)
   items.add(ArchiveItem(map,"Монако",listOf(SavedArea(Region(35.0,33.0,4.0),"Точка",route.name))))
  }
  return root to items
 }
 private fun bytes(items:List<ArchiveItem>)=ByteArrayOutputStream().also{LibraryArchive.write(it,items)}.toByteArray()
 @Test fun roundTripAndVerify(){
  val(root,items)=fixture();val data=bytes(items);assertEquals(items.size,LibraryArchive.verify(ByteArrayInputStream(data)))
  var read=emptyList<ArchiveItem>();val n=LibraryArchive.read(ByteArrayInputStream(data),File(root,"maps"),File(root,"routes")){read=it}
  assertEquals(items.size,n);assertEquals(items.map{it.label},read.map{it.label});assertTrue(read.all{it.file.isFile})
  assertEquals(items.map{it.areas},read.map{it.areas})
 }
 @Test fun rejectDamageAndTruncation(){
  val(_,items)=fixture();val data=bytes(items);val changed=data.clone().apply{this[size/2]=(this[size/2].toInt() xor 64).toByte()}
  assertTrue(runCatching{LibraryArchive.verify(ByteArrayInputStream(changed))}.isFailure)
  assertTrue(runCatching{LibraryArchive.verify(ByteArrayInputStream(data.copyOf(data.size-1)))}.isFailure)
 }
 @Test fun rejectOverwriteAndRollback(){
  val(root,items)=fixture();val data=bytes(items);val maps=File(root,"maps");val routes=File(root,"routes")
  val existing=File(routes,items.first().file.name).apply{parentFile!!.mkdirs();writeText("keep")}
  assertTrue(runCatching{LibraryArchive.read(ByteArrayInputStream(data),maps,routes){}}.isFailure);assertEquals("keep",existing.readText())
  existing.delete()
  assertTrue(runCatching{LibraryArchive.read(ByteArrayInputStream(data),maps,routes){error("commit")}}.isFailure)
  assertTrue(routes.listFiles().isNullOrEmpty());assertTrue(maps.listFiles().isNullOrEmpty())
 }
}
