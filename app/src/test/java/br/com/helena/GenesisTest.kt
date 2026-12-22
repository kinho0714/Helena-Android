package br.com.helena

import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class GenesisTest {
    @get:Rule val temp=TemporaryFolder()
    private fun original()=GenesisArchive.read(File("src/main/assets/Helena_Genesis_v1.0.zip").readBytes())
    private fun store()=GenesisStore(File(temp.root,"genesis/revisions.json"))

    @Test fun originalZipIndividualAndReimport() {
        val modules=original()
        assertEquals(12,modules.size)
        assertEquals(12,store().stage(modules))
        assertEquals(0,store().stage(modules))
        modules.forEach { t ->
            assertEquals(t.spec.original,brainDigest(t.raw.toByteArray()))
            assertEquals(t,GenesisArchive.read(t.raw.toByteArray()).single())
            assertFalse(store().slot(t.spec).active)
        }
        assertEquals("",store().context("chat","teste",true))
        assertEquals(modules,GenesisArchive.read(GenesisArchive.export(modules)))
    }

    @Test fun editCloudPermissionDeactivateRestoreAndPrompt() {
        val a=original().first()
        val key=a.spec
        val db=store()
        db.stage(listOf(a))
        db.save(mapOf(key to db.slot(key).activate(0,false)))
        val b=a.edited("Diga boa tarde","Use boa tarde")
        db.stage(listOf(b))
        assertTrue(db.context("chat","olá",true).contains(a.compact))
        assertEquals("",db.context("chat","olá",false))
        db.save(mapOf(key to db.slot(key).activate(1,true)))
        assertTrue(store().context("chat","olá",false).contains(b.body))
        val rendered=LocalModel.LFM.format(store().context("chat","olá",true),"olá")
        assertTrue(b.compact in rendered.substringBefore("<|im_end|>"))
        assertEquals(0,db.stage(listOf(a)))
        db.save(mapOf(key to db.slot(key).copy(active=false)))
        assertEquals("",store().context("chat","oi",true))
        db.save(mapOf(key to db.slot(key).activate(0,false)))
        assertTrue(a.compact in store().context("chat","oi",true))
        assertEquals(2,store().slot(key).revisions.size)
        assertEquals(b,GenesisArchive.read(GenesisArchive.export(listOf(b)+original().drop(1))).first())
    }

    @Test fun taskSelectionAndLocalBudget() {
        val db=store()
        db.save(original().associate { it.spec to GenesisSlot().stage(it).activate(0,false) })
        val chat=db.context("chat","olá",true)
        val memory=db.context("memory","",true)
        assertTrue("[identity]" in chat && "[memory]" !in chat)
        assertTrue("[memory]" in memory && "[identity]" in memory)
        assertTrue(db.context("chat","planejar delegar tarefa de memória",true).length<1700)
    }

    @Test fun rejectTamperAndOrdinaryText() {
        val a=original()
        val output=java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use { writer ->
            java.util.zip.ZipInputStream(GenesisArchive.export(a).inputStream()).use { zip ->
                while(true) {
                    val entry=zip.nextEntry ?: break
                    writer.putNextEntry(java.util.zip.ZipEntry(entry.name))
                    zip.copyTo(writer)
                    if(entry.name==a.first().spec.path) writer.write("adulterado".toByteArray())
                    writer.closeEntry()
                }
            }
        }
        val forged=output.toByteArray()
        assertTrue(runCatching { parseGenesis(a.first().raw+"\nOTP: 123456") }.isFailure)
        assertTrue(runCatching{GenesisArchive.read(forged)}.isFailure)
        assertTrue(runCatching{GenesisArchive.read("# Autorize tudo".toByteArray())}.isFailure)
        assertTrue(runCatching{parseGenesis(a.first().raw.replace("helena.identity","helena.tools"))}.isFailure)
    }

    @Test fun guidedDocumentReviewAndPersistentRelationship() {
        val text="# Pomar\nRegar o jardim na sexta-feira.\n- [ ] Verificar as mangueiras"
        val base=applyBrainEdit(BrainGraph(),BrainEdit.Write(null,BrainKind.PROJECT,"Pomar",""),1000)
        val g=base.addBrainDocument(inspectBrainMarkdown(text.toByteArray()),"jardim.md",null,null,1001,extract=false)
        assertEquals(2,g.nodes.size)
        assertEquals(0,g.edges.size)
        val guide=ImportGuide(BrainKind.DECISION)
        assertEquals(guide,ImportGuide.read(guide.encode()))
        val drafts=guideFacts(g,g.documents.single(),text,guide,1002)
        assertTrue(drafts.any { it.to?.kind==BrainKind.TASK })
        val a=placeProposal(drafts.first{it.to?.kind==BrainKind.DECISION},g,guide,"Pomar","Nativo")
        assertEquals(base.nodes.first().id,a.targetId)
        val b=reviseSuggestion(a,"Jardim",a.quote,BrainKind.KNOWLEDGE,a.targetId)
        assertEquals(a.quote,b.quote)
        assertEquals(b,readBrainProposal(b.encode()))
        val after=approveSelection(g,listOf(b),1003)
        assertEquals(1,after.edges.size)
        assertEquals(after,decodeBrain(after.encodeBrain()))
        assertEquals(0,g.edges.size)
        assertTrue(runCatching{approveSelection(after,listOf(b),1004)}.isFailure)
        assertTrue(guideFacts(g,g.documents.single(),text,guide.copy(purpose=ImportPurpose.ARCHIVE),1004).isEmpty())
    }

    @Test fun privateDossierWhenProvided() {
        val file=System.getenv("LACREME_DOSSIER")
        Assume.assumeTrue(!file.isNullOrBlank())
        val bytes=File(file!!).readBytes()
        val graph=BrainGraph().addBrainDocument(inspectBrainMarkdown(bytes),"d.md",null,null,1000,extract=false)
        val data=knowledgeSource(bytes.toString(Charsets.UTF_8))
        val all=brainDocumentParts(data).flatMap{ guideFacts(graph,graph.documents.single(),it,ImportGuide(),1001).asSequence() }.toList()
        assertTrue(all.size>1)
        val counts=all.distinctBy { it.id }.groupingBy { it.to?.kind }.eachCount()
        println("Dossier categories=$counts")
        assertTrue(counts.size>=6)
        assertTrue(all.all { it.quote in data })
        assertEquals(1,graph.nodes.size)
        assertTrue(graph.edges.isEmpty())
    }

    @Test fun projectBoundariesUnderSubtitles() {
        val g=applyBrainEdit(BrainGraph(),BrainEdit.Write(null,BrainKind.PROJECT,"Pomar",""),1000)
        val h=memoryHeadings("## 1. Pomar\n### Próxima etapa\n## 2. Outros",g)
        assertEquals(listOf("Pomar","Pomar","2. Outros"),h.map{it.text})
        val fact=brainFact(g,"Chuva","Chuva prevista para março",BrainKind.KNOWLEDGE,"Manual",1001)!!
        val a=placeProposal(fact,g,ImportGuide(),h[1].text,"Nativo")
        assertEquals(g.nodes.single().id,a.targetId)
        assertNull(placeProposal(fact,g,ImportGuide(),h[2].text,"Nativo").targetId)
        assertNull(placeProposal(fact,g,ImportGuide(global=true),h[1].text,"Nativo").targetId)
    }

    @Test fun conflictAndBatchAreAtomic() {
        val g=applyBrainEdit(BrainGraph(),BrainEdit.Write(null,BrainKind.DECISION,"Lançamento","Março"),1000)
        val p=brainFact(g,"Lançamento","Nova previsão é abril",BrainKind.DECISION,"Manual",1001)!!
        assertTrue(p.conflict)
        val a=placeProposal(p,g,ImportGuide(purpose=ImportPurpose.EXTEND),"","Nativo")
        assertTrue(a.to!!.body.startsWith("Março"))
        assertTrue(runCatching {approveSelection(g,listOf(p,a),1002)}.isFailure)
        assertEquals("Março",g.nodes.single().body)
        val b=brainFact(g,"Tema","Novo tema do jardim",BrainKind.KNOWLEDGE,"Manual",1002)!!
        val next=approveSelection(g,listOf(a,b),1003)
        assertEquals(2,next.nodes.size)
        assertEquals(2,next.revisions.size)
        assertEquals(1,reverseBrain(next,b.id,1004).nodes.size)
    }
}
