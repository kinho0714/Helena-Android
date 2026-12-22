package br.com.helena

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class HelenaCoreTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun explicitLocalNeverRoutesToCloud(){
        assertTrue(chatPlan("use Gemini",RouteMode.LOCAL,setOf(Engine.GEMINI),null).isEmpty())
        assertTrue(preferDevice(RouteMode.LOCAL,false))
        assertTrue(preferDevice(RouteMode.AUTO,true))
        assertFalse(preferDevice(RouteMode.GEMINI,true))
        assertEquals(Engine.GEMINI,chatPlan("olá",RouteMode.GEMINI,setOf(Engine.GEMINI),null).single().engine)
    }
    @Test fun teamCommandsAndDependencies(){
        val order=teamOrder("Helena, coordene: Imagem: lago\nVídeo: água em movimento")!!
        val task=draftDelegation(order,null)
        assertEquals(listOf(task.stages.first().id),task.stages.last().dependsOn)
        assertFalse(task.approved)
        assertNull(teamOrder("como funciona uma equipe?"))
    }
    @Test fun privacyAndLookup(){
        assertEquals("Pomar",queryMemory("Helena, consulte a memória Pomar"))
        val g=applyBrainEdit(BrainGraph(),BrainEdit.Write(null,BrainKind.DECISION,"Pomar","Plantar em abril"),1000)
        val p=brainFact(g,"Pomar","Novo plano para setembro",BrainKind.DECISION,"Manual",1001)!!
        assertFalse("setembro" in approvedContext(g,"Pomar",null))
        assertTrue("setembro" in approvedContext(decideBrain(g,p,1002),"Pomar",null))
        val secret=applyBrainEdit(g,BrainEdit.Write(null,BrainKind.KNOWLEDGE,"Pomar arquivo","OTP: 123456"),1003)
        assertFalse("123456" in approvedContext(secret,"Pomar",null))
    }
    @Test fun memoryReanalysisKeepsEdit(){
        val n=brainFact(BrainGraph(),"Pomar","Plantar em dezembro",BrainKind.KNOWLEDGE,"Markdown teste",1)!!
        val updated=n.copy(to=n.to!!.copy(kind=BrainKind.GOAL))
        assertEquals(updated,mergeReview(listOf(n),listOf(updated),emptySet()).single())
        val edited=reviseSuggestion(n,"Outro nome",n.quote,BrainKind.TASK,null)
        assertEquals(edited,mergeReview(listOf(edited),listOf(updated),emptySet()).single())
        assertTrue(mergeReview(emptyList(),listOf(updated),setOf(n.id)).isEmpty())
    }
    @Test fun semanticLabelsAndHistory(){
        mapOf("Planejamos iniciar em março" to BrainKind.GOAL,
            "**Decisão em aberto:** ainda não definido" to BrainKind.TASK,
            "**Modelo:** registrar a próxima entrega" to BrainKind.TASK,
            "**Base oficial:** primeira edição" to BrainKind.REFERENCE,
            "Ainda não foi implementado" to BrainKind.GOAL,
            "Funcionário: zEric GPT" to BrainKind.EMPLOYEE,
            "Decidimos adiar a publicação" to BrainKind.DECISION,
            "Documento: Bible de 18/11" to BrainKind.REFERENCE,
            "Status: em pausa em 14/12" to BrainKind.STATE,
            "Próximo passo: abrir o projeto" to BrainKind.TASK,
            "Login testado no A14" to BrainKind.RESULT).forEach { (text,kind) ->
                assertEquals(text,kind,semanticKind(text))
            }
        assertNotEquals(BrainKind.RESULT,semanticKind("Não testado no aparelho"))
    }
    @Test fun headingHierarchy(){
        val m=sourcePaths("# Dossiê\n## Pomar\n### Decisões\n## Oficina\n### Objetivos")
        assertEquals("Dossiê › Pomar › Decisões",m[3])
        assertEquals("Dossiê › Oficina › Objetivos",m[5])
    }
    @Test fun localGenesisMix(){
        val modules=GenesisArchive.read(File("src/main/assets/Helena_Genesis_v1.0.zip").readBytes())
        val db=GenesisStore(File(temp.root,"genesis.json"))
        db.save(modules.associate { it.spec to GenesisSlot().stage(it).activate(0,false) })
        val plain=db.context("chat","bom dia",true)
        assertFalse(plain.contains("[user_profile]"))
        assertTrue(plain.contains("[permissions]"))
        val plan=db.context("delegation","delegue o projeto",true)
        assertTrue("[delegation]" in plan && "[decisions]" in plan && "[memory]" in plan)
        assertEquals("",db.context("planning","planejar",false))
    }
    @Test fun heatAndMemoryIndependent(){
        assertEquals(2,modelThreads(true,8))
        assertEquals(3,modelThreads(false,8))
        assertNull(resourceNotice(null,2,false,false))
        assertNotNull(resourceNotice(null,2,false,true))
        assertNotNull(resourceNotice(null,3,false,false))
        assertNotNull(resourceNotice(1L,0,false,false))
        assertNotNull(resourceNotice(null,null,true,false))
    }
    @Test fun realFileTransferAndTamper(){
        val dir=temp.newFolder()
        val id=delegationId()
        val file=File(dir,id)
        file.writeBytes(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
        val item=DelegationArtifact(id,delegationId(),"image/png",file.length(),taskSha256(file))
        val target=File(temp.root,"in/picture.png")
        copyVerifiedImage(resolveDelegationArtifact(dir,item),target,item)
        assertArrayEquals(file.readBytes(),target.readBytes())
        file.appendText("x")
        assertTrue(runCatching {resolveDelegationArtifact(dir,item)}.isFailure)
        assertEquals(item.digest,taskSha256(target))
    }
    @Test fun manualImageCheckpoint(){
        val job=ImageVideoJob(ImageVideoPlan("manual","","Arquivo local","Chuva",true),
            step=ImageVideoStep.VIDEO_REQUEST,imageType="image/png",imageDigest="b".repeat(64))
        assertEquals(job,ImageVideoJob.read(job.toJson()))
        assertFalse(job.acceptsDownloadedImage("manual","image/png"))
    }
    @Test fun ignorePageSuggestions(){
        val script=MediaScripts.findResult("Foto do lago",false,2000L,"id")
        assertTrue("suggestion" in script && "!matches" in script)
        assertFalse("visibleText || generating" in script)
    }
    @Test fun stateAndRecovery(){
        val row=WorkRecord("lab:Q","Benchmark",WorkKind.COMPUTE,WorkStatus.RUNNING,"Caso 4",4,22)
        assertEquals(WorkStatus.PAUSED,WorkRecord.decode(row.encode()).status)
        val cases=JSONArray()
        repeat(4){cases.put(JSONObject().put("case",it+1))}
        assertEquals(setOf(1,2,3,4),completedLabCases(cases))
    }
    @Test fun providerMessages(){
        assertTrue("503" in HelenaApi.httpMessage(Engine.GEMINI,503))
        assertTrue("Timeout" in HelenaApi.httpMessage(Engine.OPENROUTER,504))
        assertTrue("limite" in HelenaApi.httpMessage(Engine.GEMINI,429))
    }
}
