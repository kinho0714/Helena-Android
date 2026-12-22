package br.com.helena

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Workspace75Test {
    private fun note(id:String,title:String,body:String,k:BrainKind=BrainKind.KNOWLEDGE)=
        BrainNode(id,title,body,k,BrainOrigin.USER,"Manual",1,1)
    private val a=note(brainProjectId(brainId("space a")),"Vila Sônia","Apelido: Vila Sul\nReferência: Cyberfield",BrainKind.PROJECT)
    private val b=note(brainProjectId(brainId("space b")),"Vila Sônia II","Projeto em teste",BrainKind.PROJECT)
    private val n=note("n","Cyberfield","Referência externa",BrainKind.REFERENCE)
    private val g=BrainGraph(nodes=listOf(a,b,n),edges=listOf(BrainEdge("e",a.id,b.id,"referência","Documento",false,1)))

    @Test fun isolatedAfterRestore(){
        val link=SpaceLinks("Resumo","Testar").change(n.id,true)
        val back=SpaceLinks.read(link.encode())
        assertEquals(link,back)
        assertEquals(listOf(a,n),g.forSpace(brainId("space a"),back).nodes)
        assertEquals(listOf(b),g.forSpace(brainId("space b"),SpaceLinks()).nodes)
        assertEquals(listOf(a),g.forSpace(brainId("space a"),back.change(n.id,false)).nodes)
        assertEquals(3,g.nodes.size)
        assertTrue("vila sul" in brainAliases(a))
        assertFalse("cyberfield" in brainAliases(a))
        assertTrue(recallMemory(g.forSpace(brainId("space b"),SpaceLinks()),"Projeto Zorbax fictício").found.isEmpty())
    }
    @Test fun exactVersionOnly(){
        val q="Qual é o próximo objetivo da versão 0.7.5 do laCreme?"
        val other=note("x","laCreme","Objetivo geral. 0.7.50 incorreto. 0.7.5.1 diferente.")
        val graph=BrainGraph(nodes=listOf(other))
        assertTrue(recallMemory(graph,q).found.isEmpty())
        val result=recallMemory(graph.copy(nodes=listOf(other,note("y","laCreme","0.7.5 Workspace\n0.7.6 Outro"))),q)
        assertEquals("0.7.5 Workspace",result.found.single().node.body)
    }
    @Test fun manualTaskRestores(){
        val t=draftDelegation("Escreva um resumo para a equipe",brainId("space a"),1000)
        val route=WorkerRoute(brainId("employee"),"zEric",OfficeLink(OfficeKind.WEB,brainId("tab")),null,true,false,"Teste")
        val pending=t.copy(approved=true,stages=listOf(t.stages.first().copy(attempt=Attempt.MANUAL,route=route)))
        val r=decodeDelegation(pending.encode())
        assertEquals(Attempt.MANUAL,r.current?.attempt)
        val finished=r.copy(stages=listOf(r.stages.single().copy(text="Entregue",attempt=Attempt.DONE)))
        val all=listOf(decodeDelegation(finished.encode()))
        assertEquals(DelegationState.DONE, tasksInSpace(all,brainId("space a")).single().state)
        assertEquals("Entregue",all.single().stages.single().text)
        assertTrue(tasksInSpace(all,brainId("space b")).isEmpty())
        assertTrue(tasksInSpace(all,null).isEmpty())
    }
    @Test fun interruptedParts(){
        val server=HelenaApi.statusFailure(Engine.GEMINI,503)
        val quota=HelenaApi.statusFailure(Engine.GEMINI,429)
        assertEquals(503,server.httpStatus)
        assertEquals(429,quota.httpStatus)
        assertNotEquals(partFailure(server),partFailure(quota))
        for(i in listOf(0,4))for(label in listOf(partFailure(server),"Pausada")){
            var progress=PartLedger()
            repeat(i){progress=progress.mark(it,"OK · Nativo")}
            val restored=PartLedger.decode(progress.mark(i,label).encode())
            assertEquals(remainingSections(8,i,setOf(i)),restored.missing(8))
            assertEquals((i until 8).toList(),restored.missing(8))
            assertEquals(listOf(i),remainingSections(8,8,setOf(i)))
        }
    }
    @Test fun hiddenTools(){
        val bad="""{"ferramenta":"listar_projetos","argumentos":"""
        assertFalse(safeAnswer("Quais projetos?",bad).contains("ferramenta"))
        assertEquals("Tudo certo",safeAnswer("Olá","Tudo certo"))
    }
    @Test fun protocolAndAvailability(){
        val pair=listOf("""{"ferramenta":"equipe.""","""listar","argumentos":{}}""")
        val call=parseToolCall(pair.joinToString(""))!!
        assertTrue(toolEnvelope("""{"ferram"""))
        assertNull(parseToolCall(pair.joinToString("")+pair.joinToString("")))
        assertEquals(ToolOutcome.REJECTED,executeTool(call.copy(name="outra"),ToolWorld(),true).outcome)
        val raw=pair.joinToString("")
        assertEquals(raw,safeAnswer("Responda em JSON",raw))
        assertFalse(textReady(true,true,setOf(OfficePermission.OFFICE_TEXT),true,OfficeAvailability.UNKNOWN,OfficeActivity.IDLE))
        assertFalse(textReady(false,true,setOf(OfficePermission.OFFICE_TEXT),true,OfficeAvailability.AVAILABLE,OfficeActivity.IDLE))
        assertTrue(textReady(true,true,setOf(OfficePermission.OFFICE_TEXT),true,OfficeAvailability.AVAILABLE,OfficeActivity.IDLE))
    }
    @Test fun aliasesAndEvidence(){
        val body="# Dados\n## Vila Sônia\n\n- Tipo: projeto de jogo.\n- Nome anterior do mesmo projeto: Sandbox3D.\n- Referência criativa: Outro exemplo."
        val graph=BrainGraph().addBrainDocument(inspectBrainMarkdown(body.toByteArray()),"teste.md",null,null,10,extract=false)
        val parts=sectionFacts(graph,graph.documents.single(),body,11)
        val item=parts.single{it.to?.kind==BrainKind.PROJECT}
        assertTrue("sandbox3d" in brainAliases(item.to!!))
        assertTrue(parts.any{it.to?.kind==BrainKind.REFERENCE})
        val first=item.copy(analyzer="abc-NATIVE · 1/8")
        val other=item.copy(analyzer="def-GEMINI · 2/8")
        assertEquals(listOf(first),mergeReview(listOf(first),listOf(other),emptySet()))
        assertTrue(mergeReview(emptyList(),listOf(other),setOf(first.id)).isEmpty())
    }
    @Test fun localConsent(){
        var calls=0
        fun simulate(m:RouteMode,enabled:Boolean,allowed:Boolean){ if(allowRemoteRecall(m,enabled,true,allowed))calls++ }
        simulate(RouteMode.LOCAL,false,true)
        simulate(RouteMode.LOCAL,true,true)
        simulate(RouteMode.AUTO,true,true)
        simulate(RouteMode.AUTO,false,false)
        assertEquals(0,calls)
        simulate(RouteMode.AUTO,false,true)
        assertEquals(1,calls)
    }
    @Test fun document(){
        val path=System.getenv("LACREME_V2")
        val bytes=if(path==null)"# Documento\n## laCreme\n- Próxima versão planejada: 0.7.5, Workspace.".toByteArray() else File(path).readBytes()
        val md=inspectBrainMarkdown(bytes)
        val graph=BrainGraph().addBrainDocument(md,"v2.md",null,null,1000,extract=false)
        val doc=graph.documents.single()
        val proposals=brainDocumentParts(knowledgeSource(String(bytes))).flatMap{ guideFacts(graph,doc,it,ImportGuide(),1001).asSequence() }.toList()
        assertTrue(proposals.any{"Workspace" in it.quote && "0.7.5" in it.quote})
        assertEquals(1,graph.addBrainDocument(md,"copia.md",null,null,1002,extract=false).documents.size)
    }
}
