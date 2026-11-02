import { useRef, useState, type FormEvent, type ReactNode } from 'react'
import {
  ArrowLeft,
  ArrowRight,
  AtSign,
  Bell,
  Building2,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  CircleHelp,
  Clock3,
  FileCheck2,
  FileText,
  FolderKanban,
  GanttChartSquare,
  Info,
  KeyRound,
  ListChecks,
  LockKeyhole,
  Mail,
  MessageSquareText,
  MoreHorizontal,
  Plus,
  Search,
  Settings2,
  Sparkles,
  Upload,
  X,
  UserRound,
} from 'lucide-react'

type Screen = 'projects' | 'project' | 'documents' | 'requests' | 'request'
type Modal = 'project' | 'document' | 'request' | 'history' | 'baseline-documents' | null
type ItemScope = 'IN_SCOPE' | 'UNCLEAR' | 'OUT_OF_SCOPE'

type Project = {
  id: string
  name: string
  client: string
  status: string
  baseline: string
  documents: number
  requests: number
  updated: string
  color: string
}

type ProjectDocument = {
  id: string
  projectId: string
  title: string
  type: string
  version: string
  effective: string
  indexing: '완료' | '처리 중'
  fileName: string
}

type BaselineVersion = {
  id: string
  projectId: string
  version: string
  effectiveDate: string
  reason: string
  documentIds: string[]
  createdAt: string
}

type RequestItem = {
  id: string
  content: string
  kind: string
  scope?: ItemScope
  reason?: string
  evidence?: string
  evidenceSource?: string
}

type ChangeRequest = {
  id: string
  projectId: string
  title: string
  status: string
  received: string
  requester: string
  channel: string
  originalText: string
  stage: 'review' | 'results'
  items: RequestItem[]
}

const seedProjects: Project[] = [
  { id: 'p-001', name: 'Weave Crypto MSA', client: '위브테크', status: '진행 중', baseline: 'v00', documents: 4, requests: 2, updated: '오늘 10:42', color: 'green' },
  { id: 'p-002', name: '통합 인증 포털 구축', client: 'KT Cloud', status: '진행 중', baseline: 'v01', documents: 7, requests: 5, updated: '어제 16:20', color: 'blue' },
  { id: 'p-003', name: '클라우드 운영 자동화', client: '한빛금융그룹', status: '기준선 준비', baseline: '미지정', documents: 2, requests: 1, updated: '10월 30일', color: 'orange' },
]

const seedDocuments: ProjectDocument[] = [
  { id: 'd-01', projectId: 'p-001', title: '서비스 마스터 계약서', type: '계약서', version: 'v00', effective: '2026.10.01', indexing: '완료', fileName: 'weave_msa_signed.pdf' },
  { id: 'd-02', projectId: 'p-001', title: '서비스 범위 정의서', type: 'SOW', version: 'v00', effective: '2026.10.01', indexing: '완료', fileName: 'service_scope_v1.pdf' },
  { id: 'd-03', projectId: 'p-001', title: '암호화 운영 명세', type: '명세서', version: 'v00', effective: '2026.10.14', indexing: '완료', fileName: 'crypto_ops_spec.pdf' },
  { id: 'd-04', projectId: 'p-001', title: '보안 부속 합의서', type: '계약서', version: 'v00', effective: '2026.10.14', indexing: '처리 중', fileName: 'security_addendum.pdf' },
  { id: 'd-05', projectId: 'p-002', title: '통합 인증 SOW', type: 'SOW', version: 'v01', effective: '2026.09.18', indexing: '완료', fileName: 'iam_sow_v2.pdf' },
]

const seedBaselines: BaselineVersion[] = [
  { id: 'b-01', projectId: 'p-001', version: 'v00', effectiveDate: '2026-10-01', reason: '최초 기준선 지정', documentIds: ['d-01', 'd-02', 'd-03', 'd-04'], createdAt: '2026.10.01' },
  { id: 'b-02', projectId: 'p-002', version: 'v01', effectiveDate: '2026-09-18', reason: 'SOW 갱신', documentIds: ['d-05'], createdAt: '2026.09.18' },
]

const seedRequests: ChangeRequest[] = [
  {
    id: 'CR-024', projectId: 'p-001', title: '암호화 키 순환 정책 추가', status: '분석 완료', received: '오늘 10:42', requester: '김민수 · 서비스기획', channel: '이메일', stage: 'results',
    originalText: '안녕하세요. 다음 분기 보안 점검 대응을 위해 암호화 키 순환 주기를 기존 연 1회에서 분기 1회로 변경하고, 키 교체 작업에 대한 이력 조회 화면도 추가해 주세요. 현재 계약 범위에 포함되는지 검토 부탁드립니다.',
    items: [
      { id: 'i-01', kind: '보안 정책', content: '암호화 키 순환 주기를 연 1회에서 분기 1회로 변경', scope: 'UNCLEAR', reason: '계약서에는 연간 보안 점검만 명시되어 있어 주기 변경 범위를 확인해야 합니다.', evidence: '암호화 키는 연 1회 이상 갱신하고 갱신 내역을 보관한다.', evidenceSource: '서비스 마스터 계약서 · 제8조 2항' },
      { id: 'i-02', kind: '기능 추가', content: '키 교체 작업 이력 조회 화면 추가', scope: 'OUT_OF_SCOPE', reason: '이력 조회 화면 개발은 현재 SOW의 기능 목록에서 확인되지 않았습니다.', evidence: '운영자 화면은 키 활성 상태와 만료 예정일을 제공한다.', evidenceSource: '서비스 범위 정의서 · 운영 기능 3.4' },
    ],
  },
  {
    id: 'CR-023', projectId: 'p-001', title: '관리자 접근 로그 보관 기간 연장', status: '항목 확인 필요', received: '10월 31일', requester: '박지은 · 보안팀', channel: '미팅', stage: 'review',
    originalText: '관리자 접근 로그 보관 기간을 90일에서 1년으로 늘리고 월간 로그 리포트를 추가로 받아보고 싶습니다.',
    items: [
      { id: 'i-03', kind: '보관 정책', content: '관리자 접근 로그 보관 기간을 90일에서 1년으로 연장' },
      { id: 'i-04', kind: '리포트', content: '월간 관리자 접근 로그 리포트 제공' },
    ],
  },
]

const scopeLabel: Record<ItemScope, string> = { IN_SCOPE: '범위 내', UNCLEAR: '추가 확인', OUT_OF_SCOPE: '범위 외' }

function App() {
  const [signedIn, setSignedIn] = useState(false)
  const [screen, setScreen] = useState<Screen>('projects')
  const [projects, setProjects] = useState(seedProjects)
  const [documents, setDocuments] = useState(seedDocuments)
  const [baselines, setBaselines] = useState(seedBaselines)
  const [requests, setRequests] = useState(seedRequests)
  const [projectId, setProjectId] = useState('p-001')
  const [requestId, setRequestId] = useState('CR-024')
  const [baselineIds, setBaselineIds] = useState<string[]>(['d-01', 'd-02', 'd-03', 'd-04'])
  const [search, setSearch] = useState('')
  const [modal, setModal] = useState<Modal>(null)
  const [toast, setToast] = useState('')
  const project = projects.find((item) => item.id === projectId) ?? projects[0]
  const currentRequest = requests.find((item) => item.id === requestId) ?? requests[0]
  const projectDocuments = documents.filter((item) => item.projectId === projectId)
  const projectRequests = requests.filter((item) => item.projectId === projectId)

  const notify = (message: string) => {
    setToast(message)
    window.setTimeout(() => setToast(''), 3000)
  }

  const goToProject = (id: string) => {
    setProjectId(id)
    setBaselineIds(baselines.find((item) => item.projectId === id)?.documentIds ?? [])
    setScreen('project')
    setSearch('')
  }

  const openRequest = (id: string) => {
    setRequestId(id)
    setScreen('request')
  }

  const createProject = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const item: Project = {
      id: `p-${Date.now()}`, name: String(data.get('name')), client: String(data.get('client')),
      status: '기준선 준비', baseline: '미지정', documents: 0, requests: 0, updated: '방금 전', color: 'green',
    }
    setProjects((current) => [item, ...current])
    setModal(null)
    notify('데모 프로젝트를 만들었습니다.')
  }

  const createDocument = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const file = data.get('file') as File | null
    const fileName = file?.name || 'demo_document.pdf'
    const item: ProjectDocument = {
      id: `d-${Date.now()}`, projectId, title: String(data.get('title')),
      type: String(data.get('type')), version: 'v01', effective: String(data.get('effective')) || '2026.11.02',
      indexing: '처리 중', fileName,
    }
    setDocuments((current) => [item, ...current])
    setProjects((current) => current.map((entry) => entry.id === projectId ? { ...entry, documents: entry.documents + 1 } : entry))
    setModal(null)
    notify('문서를 데모 목록에 추가했습니다. 실제 파일 업로드는 아직 연결되지 않았습니다.')
  }

  const createRequest = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const originalText = String(data.get('originalText'))
    const extracted = originalText.split(/[\n.!?。]+/).map((value) => value.trim()).filter((value) => value.length > 10)
    const item: ChangeRequest = {
      id: `CR-${String(Math.max(0, ...requests.map((request) => Number(request.id.replace('CR-', '')))) + 1).padStart(3, '0')}`, projectId,
      title: String(data.get('title')), status: '항목 확인 필요', received: '방금 전',
      requester: String(data.get('requester')) || '나', channel: String(data.get('channel')),
      originalText, stage: 'review',
      items: (extracted.length ? extracted : [originalText]).slice(0, 5).map((content, index) => ({
        id: `new-${Date.now()}-${index}`, kind: '요청 항목', content,
      })),
    }
    setRequests((current) => [item, ...current])
    setProjects((current) => current.map((entry) => entry.id === projectId ? { ...entry, requests: entry.requests + 1 } : entry))
    setRequestId(item.id)
    setScreen('request')
    setModal(null)
    notify('변경 요청을 등록했습니다. Agent 1 결과를 검토해 주세요. (데모)')
  }

  const updateItem = (itemId: string, patch: Partial<RequestItem>) => {
    setRequests((current) => current.map((request) => request.id !== requestId ? request : {
      ...request, items: request.items.map((item) => item.id === itemId ? { ...item, ...patch } : item),
    }))
  }

  const removeItem = (itemId: string) => {
    setRequests((current) => current.map((request) => request.id !== requestId ? request : {
      ...request, items: request.items.filter((item) => item.id !== itemId),
    }))
  }

  const addItem = () => {
    setRequests((current) => current.map((request) => request.id !== requestId ? request : {
      ...request, items: [...request.items, { id: `manual-${Date.now()}`, kind: '추가 항목', content: '' }],
    }))
  }

  const runAgentTwo = () => {
    setRequests((current) => current.map((request) => request.id !== requestId ? request : {
      ...request, status: '분석 완료', stage: 'results', items: request.items.map((item, index) => ({
        ...item,
        scope: index === 0 ? 'UNCLEAR' : index % 2 ? 'OUT_OF_SCOPE' : 'IN_SCOPE',
        reason: index === 0 ? '기준 문서에서 적용 조건을 확정하기 어렵습니다. 담당자 확인이 필요합니다.' : '현재 기준선의 문서 범위와 요청 내용을 비교했습니다.',
        evidence: index === 0 ? '키 순환 주기는 연 1회 이상으로 관리한다.' : '운영자 기능은 키 상태와 만료 예정일을 제공한다.',
        evidenceSource: index === 0 ? '서비스 마스터 계약서 · 제8조 2항' : '서비스 범위 정의서 · 운영 기능 3.4',
      })),
    }))
    notify('Agent 2 분석이 완료되었습니다. (데모 결과)')
  }

  const saveBaseline = (selectedDocumentIds: string[], effectiveDate: string, reason: string) => {
    if (!selectedDocumentIds.length) {
      notify('기준선에 포함할 문서를 먼저 선택해 주세요.')
      return
    }
    const currentVersion = Number(project.baseline.replace('v', ''))
    const nextVersion = `v${String(project.baseline === '미지정' ? 0 : currentVersion + 1).padStart(2, '0')}`
    const newBaseline: BaselineVersion = {
      id: `b-${Date.now()}`, projectId, version: nextVersion, effectiveDate, reason,
      documentIds: selectedDocumentIds, createdAt: new Date().toLocaleDateString('sv-SE'),
    }
    setBaselines((current) => [newBaseline, ...current])
    setBaselineIds(selectedDocumentIds)
    setProjects((current) => current.map((item) => {
      return item.id === projectId ? { ...item, baseline: nextVersion, status: '진행 중' } : item
    }))
    setModal(null)
    notify(`선택한 문서로 기준선 ${nextVersion}을 지정했습니다. (데모)`)
  }

  const currentBaselines = baselines.filter((item) => item.projectId === projectId)
  const openBaselineEditor = () => setModal('baseline-documents')

  if (!signedIn) {
    return <LoginScreen onDemo={() => setSignedIn(true)} toast={toast} onClearToast={() => setToast('')} />
  }

  return (
    <div className="workspace-shell">
      <aside className="app-sidebar">
        <button className="wordmark" onClick={() => setScreen('projects')} aria-label="Brand Message 홈"><span className="logo-mark"><i /><i /><i /></span><strong className="brand-wordmark">Brand Message</strong></button>
        <button className="org-switch"><span className="org-avatar">W</span><span><strong>위브테크</strong><small>워크스페이스</small></span><ChevronDown size={15} /></button>
        <div className="side-label">WORKSPACE</div>
        <button className={`side-link ${screen === 'projects' ? 'active' : ''}`} onClick={() => setScreen('projects')}><FolderKanban size={18} />프로젝트<span className="side-count">{projects.length}</span></button>
        {screen !== 'projects' && <>
          <div className="side-project-label"><span className="side-project-dot" />{project.name}</div>
          <button className={`side-link ${screen === 'project' ? 'active' : ''}`} onClick={() => setScreen('project')}><GanttChartSquare size={18} />프로젝트 개요</button>
          <button className={`side-link ${screen === 'documents' ? 'active' : ''}`} onClick={() => setScreen('documents')}><FileText size={18} />문서 · 기준선<span className="side-count">{projectDocuments.length}</span></button>
          <button className={`side-link ${screen === 'requests' || screen === 'request' ? 'active' : ''}`} onClick={() => setScreen('requests')}><ListChecks size={18} />변경 요청<span className="side-count warm">{projectRequests.length}</span></button>
        </>}
        <div className="sidebar-agent"><div className="sidebar-agent-title"><span><Sparkles size={14} /></span>Brand Message Agent <i /></div><p>요청 항목과 기준 문서를 연결해 검토를 돕습니다.</p><div className="agent-activity"><span /><span /><span /></div><small>분석 엔진 대기 중</small></div>
        <div className="sidebar-bottom"><button className="side-link" onClick={() => notify('알림 설정은 준비 중입니다.')}><Settings2 size={17} />설정</button><button className="profile-menu" onClick={() => { setSignedIn(false); setScreen('projects') }}><span className="profile-avatar">도</span><span><strong>김도윤</strong><small>워크스페이스 관리자</small></span><MoreHorizontal size={18} /></button></div>
      </aside>

      <main className="workspace-main">
        <header className="workspace-topbar"><div className="top-breadcrumb"><button onClick={() => setScreen('projects')}>프로젝트</button><ChevronRight size={14} />{screen === 'projects' ? <strong>전체 프로젝트</strong> : <><button onClick={() => setScreen('project')}>{project.name}</button><ChevronRight size={14} /><strong>{screenLabel(screen)}</strong></>}</div><div className="top-actions"><span className="demo-label"><i />데모 모드</span><button className="top-icon" aria-label="도움말" onClick={() => notify('도움말은 준비 중입니다.')}><CircleHelp size={18} /></button><button className="top-icon top-bell" aria-label="알림" onClick={() => notify('새 알림이 없습니다.')}><Bell size={18} /><i /></button><span className="top-separator" /><span className="profile-avatar small-avatar">도</span></div></header>
        {screen === 'projects' && <ProjectsScreen projects={projects.filter((item) => `${item.name} ${item.client}`.toLowerCase().includes(search.toLowerCase()))} search={search} setSearch={setSearch} onOpen={goToProject} onCreate={() => setModal('project')} />}
        {screen === 'project' && <ProjectScreen project={project} baseline={currentBaselines[0]} documents={projectDocuments} baselineIds={baselineIds} requests={projectRequests} onDocuments={() => setScreen('documents')} onRequests={() => setScreen('requests')} onNewRequest={() => setModal('request')} onOpenRequest={openRequest} onEditBaseline={openBaselineEditor} onNewBaseline={openBaselineEditor} />}
        {screen === 'documents' && <DocumentsScreen project={project} baseline={currentBaselines[0]} documents={projectDocuments} baselineIds={baselineIds} setBaselineIds={setBaselineIds} onUpload={() => setModal('document')} onSetBaseline={openBaselineEditor} onHistory={() => setModal('history')} />}
        {screen === 'requests' && <RequestsScreen project={project} requests={projectRequests} onCreate={() => setModal('request')} onOpen={openRequest} />}
        {screen === 'request' && <RequestDetail request={currentRequest} project={project} onBack={() => setScreen('requests')} onUpdate={updateItem} onRemove={removeItem} onAdd={addItem} onRunAgentTwo={runAgentTwo} onChangeScope={(id, scope) => updateItem(id, { scope })} notify={notify} />}
      </main>

      {modal === 'project' && <Dialog title="새 프로젝트" kicker="PROJECT SETUP" onClose={() => setModal(null)} onSubmit={createProject} submitLabel="프로젝트 생성"><Field label="프로젝트명"><input name="name" placeholder="예: 고객 포털 고도화" required /></Field><Field label="고객사"><input name="client" placeholder="회사명을 입력하세요" required /></Field><p className="dialog-hint"><Info size={15} /> 프로젝트를 생성한 뒤 계약 문서와 기준선을 등록할 수 있습니다.</p></Dialog>}
      {modal === 'document' && <Dialog title="문서 등록" kicker="PROJECT DOCUMENTS" onClose={() => setModal(null)} onSubmit={createDocument} submitLabel="문서 등록"><Field label="문서명"><input name="title" placeholder="문서명을 입력하세요" required /></Field><div className="form-two"><Field label="문서 유형"><select name="type"><option>계약서</option><option>SOW</option><option>명세서</option><option>기타</option></select></Field><Field label="적용일"><input name="effective" type="date" /></Field></div><label className="file-drop"><Upload size={19} /><strong>파일을 선택하거나 여기에 놓으세요</strong><span>PDF, DOCX · 데모에서는 업로드를 저장하지 않습니다</span><input name="file" type="file" accept=".pdf,.doc,.docx" /></label></Dialog>}
      {modal === 'request' && <Dialog title="변경 요청 등록" kicker="NEW CHANGE REQUEST" onClose={() => setModal(null)} onSubmit={createRequest} submitLabel="요청 등록 후 항목 확인"><Field label="요청 제목"><input name="title" placeholder="요청 내용을 짧게 요약하세요" required /></Field><div className="form-two"><Field label="요청자"><input name="requester" placeholder="요청자 이름" /></Field><Field label="접수 경로"><select name="channel"><option>이메일</option><option>미팅</option><option>메신저</option><option>기타</option></select></Field></div><Field label="요청 원문"><textarea name="originalText" rows={5} placeholder="고객 요청 원문을 그대로 입력하세요" required /></Field><p className="dialog-hint"><Sparkles size={15} /> 등록 후 Agent 1이 항목화한 데모 결과를 확인하고 수정할 수 있습니다.</p></Dialog>}
      {modal === 'history' && <BaselineHistoryDialog project={project} baselines={currentBaselines} onClose={() => setModal(null)} />}
      {modal === 'baseline-documents' && <BaselineDocumentPicker project={project} documents={projectDocuments} initialIds={baselineIds} onClose={() => setModal(null)} onSave={saveBaseline} />}
      {toast && <div className="toast-message"><span><Check size={14} /></span>{toast}<button aria-label="알림 닫기" onClick={() => setToast('')}><X size={15} /></button></div>}
    </div>
  )
}

function screenLabel(screen: Screen) {
  if (screen === 'project') return '프로젝트 개요'
  if (screen === 'documents') return '문서 · 기준선'
  if (screen === 'requests') return '변경 요청'
  if (screen === 'request') return '요청 상세'
  return '전체 프로젝트'
}

function LoginScreen({ onDemo, toast, onClearToast }: { onDemo: () => void; toast: string; onClearToast: () => void }) {
  type AuthMode = 'login' | 'signup-profile' | 'signup-verify' | 'signup-password' | 'onboarding' | 'workspace-create' | 'invite-confirm' | 'reset-email' | 'reset-sent' | 'reset-password'
  const [mode, setMode] = useState<AuthMode>('login')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [verificationCode, setVerificationCode] = useState(['', '', '', '', '', ''])
  const [allAgreed, setAllAgreed] = useState(false)
  const [termsAgreed, setTermsAgreed] = useState(false)
  const [privacyAgreed, setPrivacyAgreed] = useState(false)
  const [marketingAgreed, setMarketingAgreed] = useState(false)
  const [notice, setNotice] = useState('')
  const [workspaceName, setWorkspaceName] = useState('')
  const codeInputs = useRef<Array<HTMLInputElement | null>>([])

  const stepIndex = mode === 'signup-profile' ? 1 : mode === 'signup-verify' ? 2 : mode === 'signup-password' ? 3 : 0
  const backToLogin = () => {
    setMode('login')
    setNotice('')
  }
  const submitProfile = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setVerificationCode(['', '', '', '', '', ''])
    setNotice(`인증번호 6자리를 ${email}로 보냈습니다. (데모 화면)`)
    setMode('signup-verify')
  }
  const updateCode = (index: number, value: string) => {
    const digits = value.replace(/\D/g, '')
    if (digits.length > 1) {
      const pasted = digits.slice(0, 6).split('')
      setVerificationCode((current) => current.map((digit, position) => pasted[position] ?? digit))
      codeInputs.current[Math.min(pasted.length, 5)]?.focus()
      return
    }
    setVerificationCode((current) => current.map((digit, position) => position === index ? digits : digit))
    if (digits && index < 5) codeInputs.current[index + 1]?.focus()
  }
  const submitVerification = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (verificationCode.join('').length !== 6) return
    setNotice('이메일 인증이 완료되었습니다.')
    setMode('signup-password')
  }
  const submitPassword = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (password.length < 8) {
      setNotice('비밀번호는 8자 이상 입력해 주세요.')
      return
    }
    if (password !== confirmPassword) {
      setNotice('비밀번호가 서로 일치하지 않습니다.')
      return
    }
    if (!termsAgreed || !privacyAgreed) {
      setNotice('필수 약관에 동의해 주세요.')
      return
    }
    setNotice('계정이 생성되었습니다. 시작 방법을 선택해 주세요.')
    setMode('onboarding')
  }
  const submitResetEmail = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setNotice(`비밀번호 재설정 링크를 ${email}로 보냈습니다. (데모 화면)`)
    setMode('reset-sent')
  }
  const submitResetPassword = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (password.length < 8 || password !== confirmPassword) {
      setNotice(password.length < 8 ? '비밀번호는 8자 이상 입력해 주세요.' : '비밀번호가 서로 일치하지 않습니다.')
      return
    }
    setPassword('')
    setConfirmPassword('')
    setMode('login')
    setNotice('새 비밀번호가 설정되었습니다. 다시 로그인해 주세요.')
  }
  const toggleAllAgreed = (checked: boolean) => {
    setAllAgreed(checked)
    setTermsAgreed(checked)
    setPrivacyAgreed(checked)
    setMarketingAgreed(checked)
  }
  const updateRequiredConsent = (terms: boolean, privacy: boolean, marketing: boolean) => {
    setTermsAgreed(terms)
    setPrivacyAgreed(privacy)
    setMarketingAgreed(marketing)
    setAllAgreed(terms && privacy && marketing)
  }

  if (mode === 'onboarding') {
    return <main className="onboarding-screen">
      <section className="onboarding-container">
        <header className="onboarding-heading"><h1>어떻게 시작하시겠어요?</h1><p>새로운 작업 공간을 만들거나, 팀에서 보낸 초대를 통해 시작할 수 있어요.</p></header>
        <div className="onboarding-choice-grid">
          <article className="onboarding-choice-card"><div><h2>새 워크스페이스</h2><p>회사 정보를 등록하고 프로젝트를 관리할 작업 공간을 만들어 보세요.</p></div><button className="onboarding-choice-button primary" onClick={() => { setNotice(''); setMode('workspace-create') }}>워크스페이스 생성</button></article>
          <article className="onboarding-choice-card"><div><h2>초대받고 시작</h2><p>팀에서 보낸 초대를 확인하고 기존 워크스페이스에 참여하세요.</p></div><button className="onboarding-choice-button secondary" onClick={() => { setNotice(''); setMode('invite-confirm') }}>초대 확인하기</button></article>
        </div>
      </section>
    </main>
  }

  return <div className="login-screen">
    <div className="login-left">
      <div className="login-brand"><strong className="brand-wordmark">Brand Message</strong></div>
      <div className="login-message"><p>복잡한 변경을<br />함께 결정하는 공간.</p></div>
      <div className="login-preview" aria-label="Brand Message의 주요 흐름">
        <span className="preview-badge">하나의 기준</span>
        <strong>문서에서 근거를 찾고,<br />결정까지 이어가세요.</strong>
        <div className="preview-steps"><span>01. 기준 문서</span><ArrowRight size={12} /><span>02. 검토</span><ArrowRight size={12} /><span>03. 결정</span></div>
      </div>
    </div>
    <section className="login-right"><div className={`login-card auth-card ${mode !== 'login' ? 'auth-card-flow' : ''}`}>
      {mode === 'login' && <>
        <h2>만나서 반가워요</h2><p>업무용 이메일로 로그인하세요.</p>
        <form className="auth-form" onSubmit={(event) => { event.preventDefault(); onDemo() }}><label className="auth-field"><span>이메일</span><span className="auth-input-wrap"><AtSign size={16} /><input type="email" autoComplete="email" placeholder="name@company.com" required /></span></label><label className="auth-field"><span>비밀번호</span><span className="auth-input-wrap"><LockKeyhole size={16} /><input type="password" autoComplete="current-password" placeholder="비밀번호를 입력하세요" required /></span></label><button className="auth-primary" type="submit">로그인<ArrowRight size={16} /></button></form>
        <div className="login-inline-links"><button onClick={() => { setNotice(''); setMode('signup-profile') }}>새 계정 만들기</button><span /><button onClick={() => { setNotice(''); setMode('reset-email') }}>비밀번호 찾기</button></div>
      </>}

      {mode.startsWith('signup-') && <>
        <AuthBack onClick={() => { setNotice(''); setMode(mode === 'signup-profile' ? 'login' : mode === 'signup-verify' ? 'signup-profile' : 'signup-verify') }} />
        <AuthProgress current={stepIndex} />
        {mode === 'signup-profile' && <><span className="login-card-kicker">CREATE ACCOUNT · 01</span><h2>새 계정 만들기</h2><p>이름과 회사 이메일을 입력해 주세요.</p><form className="auth-form" onSubmit={submitProfile}><label className="auth-field"><span>이름</span><span className="auth-input-wrap"><UserRound size={16} /><input value={name} onChange={(event) => setName(event.target.value)} autoComplete="name" placeholder="이름을 입력하세요" required /></span></label><label className="auth-field"><span>이메일</span><span className="auth-input-wrap"><AtSign size={16} /><input type="email" value={email} onChange={(event) => setEmail(event.target.value)} autoComplete="email" placeholder="name@company.com" required /></span></label><button className="auth-primary" type="submit">이메일 인증하기<ArrowRight size={16} /></button></form></>}
        {mode === 'signup-verify' && <><span className="login-card-kicker">EMAIL VERIFICATION · 02</span><h2>이메일을 확인해 주세요</h2><p><strong className="auth-emphasis">{email}</strong> 주소로 보낸 인증번호 6자리를 입력해 주세요.</p><form className="auth-form" onSubmit={submitVerification}><div className="otp-inputs" aria-label="이메일 인증번호 6자리">{verificationCode.map((digit, index) => <input key={index} ref={(element) => { codeInputs.current[index] = element }} aria-label={`인증번호 ${index + 1}번째 자리`} inputMode="numeric" autoComplete={index === 0 ? 'one-time-code' : 'off'} maxLength={1} value={digit} onChange={(event) => updateCode(index, event.target.value)} onKeyDown={(event) => { if (event.key === 'Backspace' && !digit && index > 0) codeInputs.current[index - 1]?.focus() }} onPaste={(event) => { event.preventDefault(); updateCode(index, event.clipboardData.getData('text')) }} />)}</div><button className="auth-primary" type="submit" disabled={verificationCode.join('').length !== 6}>인증 완료<Check size={16} /></button><button className="auth-text-button" type="button" onClick={() => setNotice(`인증번호를 ${email}로 다시 보냈습니다. (데모 화면)`)}>인증번호 다시 받기</button></form></>}
        {mode === 'signup-password' && <><span className="login-card-kicker">SECURE ACCOUNT · 03</span><h2>비밀번호를 설정해 주세요</h2><p>계정 보호를 위해 8자 이상의 비밀번호를 사용해 주세요.</p><form className="auth-form" onSubmit={submitPassword}><label className="auth-field"><span>비밀번호</span><span className="auth-input-wrap"><LockKeyhole size={16} /><input type="password" value={password} onChange={(event) => setPassword(event.target.value)} autoComplete="new-password" placeholder="8자 이상 입력" required minLength={8} /></span></label><label className="auth-field"><span>비밀번호 확인</span><span className="auth-input-wrap"><LockKeyhole size={16} /><input type="password" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} autoComplete="new-password" placeholder="비밀번호를 다시 입력" required minLength={8} /></span></label><div className="consent-list"><label className="consent-check all"><input type="checkbox" checked={allAgreed} onChange={(event) => toggleAllAgreed(event.target.checked)} /><span>전체 약관에 동의합니다</span></label><label className="consent-check"><input type="checkbox" checked={termsAgreed} onChange={(event) => updateRequiredConsent(event.target.checked, privacyAgreed, marketingAgreed)} /><span><b>[필수]</b> 서비스 이용약관 동의</span><button type="button" onClick={() => setNotice('서비스 이용약관 내용을 확인해 주세요.')}>보기</button></label><label className="consent-check"><input type="checkbox" checked={privacyAgreed} onChange={(event) => updateRequiredConsent(termsAgreed, event.target.checked, marketingAgreed)} /><span><b>[필수]</b> 개인정보 수집 및 이용 동의</span><button type="button" onClick={() => setNotice('개인정보 처리 내용을 확인해 주세요.')}>보기</button></label><label className="consent-check"><input type="checkbox" checked={marketingAgreed} onChange={(event) => updateRequiredConsent(termsAgreed, privacyAgreed, event.target.checked)} /><span>[선택] 소식 및 혜택 알림 수신</span></label></div><button className="auth-primary" type="submit">동의하고 계정 만들기<ArrowRight size={16} /></button></form></>}
      </>}

      {mode === 'workspace-create' && <><AuthBack onClick={() => setMode('onboarding')} /><span className="onboarding-icon"><Building2 size={20} /></span><span className="login-card-kicker">NEW WORKSPACE</span><h2>워크스페이스 만들기</h2><p>팀에서 사용할 공간 이름을 정해 주세요.</p><form className="auth-form" onSubmit={(event) => { event.preventDefault(); onDemo() }}><label className="auth-field"><span>워크스페이스 이름</span><span className="auth-input-wrap"><Building2 size={16} /><input value={workspaceName} onChange={(event) => setWorkspaceName(event.target.value)} placeholder="예: 위브테크" required /></span></label><button className="auth-primary" type="submit">워크스페이스 생성<ArrowRight size={16} /></button></form></>}

      {mode === 'invite-confirm' && <><AuthBack onClick={() => setMode('onboarding')} /><span className="onboarding-icon blue"><Mail size={20} /></span><span className="login-card-kicker">JOIN A WORKSPACE</span><h2>초대를 확인해 주세요</h2><p>초대받은 이메일 주소와 초대 코드를 입력하면 팀에 참여합니다.</p><form className="auth-form" onSubmit={(event) => { event.preventDefault(); onDemo() }}><label className="auth-field"><span>초대받은 이메일</span><span className="auth-input-wrap"><AtSign size={16} /><input type="email" defaultValue={email} placeholder="초대받은 이메일 주소" required /></span></label><label className="auth-field"><span>초대 코드</span><span className="auth-input-wrap"><KeyRound size={16} /><input placeholder="초대 메일의 코드를 입력하세요" required /></span></label><button className="auth-primary" type="submit">초대 확인하기<ArrowRight size={16} /></button></form></>}

      {mode === 'reset-email' && <><AuthBack onClick={backToLogin} /><span className="onboarding-icon blue"><Mail size={20} /></span><span className="login-card-kicker">PASSWORD RECOVERY · 01</span><h2>비밀번호를 잊으셨나요?</h2><p>가입한 이메일로 비밀번호 재설정 링크를 보내드립니다.</p><form className="auth-form" onSubmit={submitResetEmail}><label className="auth-field"><span>이메일</span><span className="auth-input-wrap"><AtSign size={16} /><input type="email" value={email} onChange={(event) => setEmail(event.target.value)} autoComplete="email" placeholder="name@company.com" required /></span></label><button className="auth-primary" type="submit">재설정 링크 보내기<ArrowRight size={16} /></button></form></>}

      {mode === 'reset-sent' && <><span className="onboarding-icon"><Mail size={20} /></span><span className="login-card-kicker">CHECK YOUR EMAIL · 02</span><h2>메일을 보냈습니다</h2><p><strong className="auth-emphasis">{email}</strong> 받은 편지함에서 재설정 링크를 확인해 주세요.</p><div className="reset-mail-card"><Mail size={18} /><span><strong>비밀번호 재설정 메일</strong><small>메일의 링크를 누르면 새 비밀번호를 설정할 수 있습니다.</small></span></div><button className="auth-primary reset-continue" onClick={() => { setPassword(''); setConfirmPassword(''); setNotice(''); setMode('reset-password') }}>메일 확인했어요<ArrowRight size={16} /></button><button className="auth-text-button" onClick={() => setNotice(`재설정 메일을 ${email}로 다시 보냈습니다. (데모 화면)`)}>메일 다시 보내기</button></>}

      {mode === 'reset-password' && <><AuthBack onClick={() => setMode('reset-sent')} /><span className="login-card-kicker">NEW PASSWORD · 03</span><h2>새 비밀번호 설정</h2><p>새로운 비밀번호를 입력해 주세요. 설정 완료 후 로그인 화면으로 이동합니다.</p><form className="auth-form" onSubmit={submitResetPassword}><label className="auth-field"><span>새 비밀번호</span><span className="auth-input-wrap"><LockKeyhole size={16} /><input type="password" value={password} onChange={(event) => setPassword(event.target.value)} autoComplete="new-password" placeholder="8자 이상 입력" required minLength={8} /></span></label><label className="auth-field"><span>새 비밀번호 확인</span><span className="auth-input-wrap"><LockKeyhole size={16} /><input type="password" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} autoComplete="new-password" placeholder="비밀번호를 다시 입력" required minLength={8} /></span></label><button className="auth-primary" type="submit">비밀번호 변경<Check size={16} /></button></form></>}

      {notice && <div className="auth-notice" role="status"><Info size={14} />{notice}<button aria-label="안내 닫기" onClick={() => setNotice('')}><X size={14} /></button></div>}
    </div><div className="login-foot"><a href="#privacy">개인정보 처리방침</a><span>·</span><a href="#support">도움이 필요하신가요?</a></div></section>
    {toast && <div className="toast-message"><span><Info size={14} /></span>{toast}<button aria-label="알림 닫기" onClick={onClearToast}><X size={15} /></button></div>}
  </div>
}

function AuthBack({ onClick }: { onClick: () => void }) {
  return <button className="auth-back" type="button" onClick={onClick}><ArrowLeft size={15} />뒤로</button>
}

function AuthProgress({ current }: { current: number }) {
  return <div className="auth-progress" aria-label={`계정 만들기 ${current}/3 단계`}>{['정보 입력', '이메일 인증', '계정 설정'].map((step, index) => <div className={index + 1 <= current ? 'active' : ''} key={step}><span>{index + 1 < current ? <Check size={11} /> : `0${index + 1}`}</span><small>{step}</small></div>)}</div>
}

function PageHeading({ eyebrow, title, description, children }: { eyebrow: string; title: string; description: string; children?: ReactNode }) {
  return <div className="page-heading"><div><div className="eyebrow"><span />{eyebrow}</div><h1>{title}<b>.</b></h1><p>{description}</p></div>{children && <div className="heading-buttons">{children}</div>}</div>
}

function ProjectsScreen({ projects, search, setSearch, onOpen, onCreate }: { projects: Project[]; search: string; setSearch: (value: string) => void; onOpen: (id: string) => void; onCreate: () => void }) {
  return <div className="page-wrap projects-page"><PageHeading eyebrow="YOUR WORKSPACE" title="프로젝트" description="프로젝트 문서와 변경 요청을 한곳에서 관리하세요."><button className="primary-button" onClick={onCreate}><Plus size={16} />새 프로젝트</button></PageHeading><div className="projects-toolbar"><div className="projects-count"><strong>내 프로젝트</strong><span>{projects.length}개</span></div><label className="search-box"><Search size={16} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="프로젝트명 또는 고객사 검색" /></label><button className="filter-button" aria-label="정렬" onClick={() => setSearch('')}><Settings2 size={16} /></button></div><div className="project-grid">{projects.map((item) => <button className="project-card" key={item.id} onClick={() => onOpen(item.id)}><div className="project-card-top"><span className={`project-emblem ${item.color}`}><FolderKanban size={19} /></span><span className={`project-state ${item.baseline === '미지정' ? 'needs-baseline' : ''}`}><i />{item.status}</span><MoreHorizontal size={18} className="project-more" /></div><span className="project-client">{item.client}</span><strong className="project-name">{item.name}</strong><div className="project-card-meta"><span><FileText size={14} />문서 {item.documents}</span><span><ListChecks size={14} />요청 {item.requests}</span></div><div className="project-card-footer"><span>현재 기준선 <b>{item.baseline}</b></span><span>{item.updated}</span></div></button>)}</div><div className="projects-note"><Info size={15} />프로젝트별 문서를 등록하고 현재 기준선을 지정하면 변경 요청 분석을 시작할 수 있습니다.</div></div>
}

function ProjectScreen({ project, baseline, documents, baselineIds, requests, onDocuments, onRequests, onNewRequest, onOpenRequest, onEditBaseline, onNewBaseline }: { project: Project; baseline?: BaselineVersion; documents: ProjectDocument[]; baselineIds: string[]; requests: ChangeRequest[]; onDocuments: () => void; onRequests: () => void; onNewRequest: () => void; onOpenRequest: (id: string) => void; onEditBaseline: () => void; onNewBaseline: () => void }) {
  const indexedCount = documents.filter((document) => document.indexing === '완료').length
  const reviewCount = requests.filter((request) => request.stage === 'review').length
  const currentBaselineDocuments = documents.filter((document) => baselineIds.includes(document.id))
  const metrics = [
    { label: '등록 문서', value: `${documents.length}건`, detail: '프로젝트 전체', tone: 'sage' },
    { label: '색인 완료', value: `${indexedCount}건`, detail: `전체 ${documents.length}건`, tone: 'blue' },
    { label: '현재 기준선', value: project.baseline, detail: `${currentBaselineDocuments.length}개 문서 포함`, tone: 'green' },
    { label: '기준선 이력', value: `${project.baseline === '미지정' ? 0 : Number(project.baseline.slice(1)) + 1}개`, detail: '적용 버전', tone: 'gold' },
    { label: '변경 요청', value: `${requests.length}건`, detail: '전체 요청', tone: 'coral' },
    { label: '확인 대기', value: `${reviewCount}건`, detail: '항목 검토 필요', tone: 'slate' },
  ]

  return <div className="page-wrap project-detail-page">
    <PageHeading eyebrow={`PROJECT · ${project.client.toUpperCase()}`} title={project.name} description="계약 문서를 기준선으로 관리하고 변경 요청의 범위를 검토합니다.">
      <button className="secondary-button" onClick={onNewRequest}><Plus size={15} />변경 요청 등록</button>
      <button className="primary-button" onClick={onNewBaseline}><Plus size={15} />새 기준선 등록</button>
    </PageHeading>
    <section className="baseline-metrics" aria-label="프로젝트 요약">
      {metrics.map((metric) => <article className="baseline-metric" key={metric.label}><span className={`metric-marker ${metric.tone}`} /><small>{metric.label}</small><strong>{metric.value}</strong><span>{metric.detail}</span></article>)}
    </section>
    <section className="content-section baseline-project-panel">
      <div className="baseline-panel-heading"><div><span className="panel-kicker">DOCUMENT BASELINE</span><h2>문서 기준</h2><p>현재 적용 중인 기준선과 포함 문서를 관리합니다.</p></div><div className="baseline-actions"><button className="secondary-button" onClick={onDocuments}>문서 전체 보기<ArrowRight size={14} /></button><button className="primary-button" onClick={onEditBaseline}><Settings2 size={15} />기준선 수정</button></div></div>
      <div className="baseline-active-bar"><span className="baseline-active-icon"><FileCheck2 size={16} /></span><span><small>현재 적용 중</small><strong>{project.baseline}</strong></span><i /><span className="baseline-effective"><small>적용일</small><strong>{baseline?.effectiveDate.replace(/-/g, '.') ?? '적용일 미지정'}</strong></span><span className="baseline-document-total"><strong>{currentBaselineDocuments.length}</strong><small>포함 문서</small></span><button className="history-link" onClick={onDocuments}>변경 이력 <ChevronDown size={14} /></button></div>
      <div className="baseline-document-table"><div className="table-head baseline-row-grid"><span>문서명</span><span>문서 유형</span><span>버전</span><span>적용일</span><span>색인 상태</span><span>기준선</span><span /></div>{documents.map((document) => <div className="baseline-row-grid baseline-document-row" key={document.id}><span className="doc-title-cell"><span className="file-type-icon"><FileText size={16} /></span><span><strong>{document.title}</strong><small>{document.fileName}</small></span></span><span><TypeTag>{document.type}</TypeTag></span><span className="version-cell">{document.version}</span><span>{document.effective}</span><span><StatusChip label={document.indexing} tone={document.indexing === '완료' ? 'green' : 'blue'} /></span><span>{baselineIds.includes(document.id) ? <span className="included-label"><Check size={12} />포함</span> : <span className="excluded-label">미포함</span>}</span><button className="row-action" aria-label={`${document.title} 문서 관리`} onClick={onDocuments}><MoreHorizontal size={17} /></button></div>)}{documents.length === 0 && <div className="empty-documents"><FileText size={20} /><strong>등록된 문서가 없습니다</strong><button onClick={onDocuments}>문서 등록하기<ArrowRight size={14} /></button></div>}</div>
      <div className="baseline-panel-footer"><span><Info size={14} />기준선을 수정하면 새 버전으로 저장되며 이전 적용 이력은 유지됩니다.</span><button onClick={onEditBaseline}>기준선 문서 선택<ArrowRight size={14} /></button></div>
    </section>
    <section className="content-section project-requests-panel"><SectionHeading eyebrow="CHANGE REQUESTS" title="최근 변경 요청" action="요청 목록" onAction={onRequests} /><div className="request-list compact-list">{requests.slice(0, 3).map((request) => <button key={request.id} className="request-row" onClick={() => onOpenRequest(request.id)}><span className="request-id">{request.id}</span><span className="request-title-wrap"><strong>{request.title}</strong><small>{request.requester} · {request.received}</small></span><StatusChip label={request.status} tone={request.stage === 'results' ? 'green' : 'amber'} /><ChevronRight size={16} /></button>)}</div></section>
  </div>
}

function DocumentsScreen({ project, baseline, documents, baselineIds, setBaselineIds, onUpload, onSetBaseline, onHistory }: { project: Project; baseline?: BaselineVersion; documents: ProjectDocument[]; baselineIds: string[]; setBaselineIds: (ids: string[]) => void; onUpload: () => void; onSetBaseline: () => void; onHistory: () => void }) {
  const toggle = (id: string) => setBaselineIds(baselineIds.includes(id) ? baselineIds.filter((value) => value !== id) : [...baselineIds, id])
  return <div className="page-wrap">
    <PageHeading eyebrow="DOCUMENTS & BASELINE" title="문서 · 기준선" description={`${project.name}의 계약·SOW·명세서를 관리하고 분석 기준을 지정합니다.`}>
      <button className="secondary-button" onClick={onHistory}><Clock3 size={15} />기준선 이력</button>
      <button className="secondary-button" onClick={onSetBaseline}><Settings2 size={15} />기준선 수정</button>
      <button className="primary-button" onClick={onUpload}><Upload size={15} />문서 등록</button>
    </PageHeading>
    <div className="baseline-banner"><span className="baseline-banner-icon"><FileCheck2 size={18} /></span><div><small>현재 적용 중인 기준선</small><strong>{project.baseline} <span>·</span> {baseline?.effectiveDate.replace(/-/g, '.') ?? '적용일 미지정'} · 문서 {baselineIds.length}건 포함</strong></div><button onClick={onSetBaseline}>새 기준선 등록 <Plus size={14} /></button></div>
    <div className="document-toolbar"><div><strong>등록 문서</strong><span>{documents.length}개</span></div><label className="doc-select-all"><input type="checkbox" checked={documents.length > 0 && baselineIds.length === documents.length} onChange={() => setBaselineIds(baselineIds.length === documents.length ? [] : documents.map((item) => item.id))} />기준선에 포함</label></div>
    <div className="document-table"><div className="table-head doc-table-grid"><span>문서명</span><span>유형</span><span>버전</span><span>적용일</span><span>색인 상태</span><span>기준선</span><span /></div>{documents.map((document) => <div className="doc-table-grid document-table-row" key={document.id}><span className="doc-title-cell"><span className="file-type-icon"><FileText size={17} /></span><span><strong>{document.title}</strong><small>{document.fileName}</small></span></span><span><TypeTag>{document.type}</TypeTag></span><span className="version-cell">{document.version}</span><span>{document.effective}</span><span><StatusChip label={document.indexing} tone={document.indexing === '완료' ? 'green' : 'blue'} /></span><span><input className="baseline-checkbox" type="checkbox" checked={baselineIds.includes(document.id)} onChange={() => toggle(document.id)} aria-label={`${document.title} 기준선 포함`} /></span><button className="row-action" aria-label={`${document.title} 작업`} onClick={onUpload}><MoreHorizontal size={17} /></button></div>)}</div>
    <div className="baseline-footnote"><Info size={15} /><span>기준선 수정은 새 버전으로 저장되며 이전 기준선은 이력에 남습니다.</span><button onClick={onSetBaseline}>선택 문서로 기준선 저장<ArrowRight size={14} /></button></div>
  </div>
}

function RequestsScreen({ project, requests, onCreate, onOpen }: { project: Project; requests: ChangeRequest[]; onCreate: () => void; onOpen: (id: string) => void }) {
  return <div className="page-wrap"><PageHeading eyebrow="CHANGE REQUESTS" title="변경 요청" description={`${project.name}에 접수된 고객 요청과 Agent 분석 상태를 확인합니다.`}><button className="primary-button" onClick={onCreate}><Plus size={16} />요청 등록</button></PageHeading><div className="request-stats"><div><span>전체 요청</span><strong>{requests.length}</strong></div><div><span>항목 확인 필요</span><strong>{requests.filter((request) => request.stage === 'review').length}</strong></div><div><span>분석 완료</span><strong>{requests.filter((request) => request.stage === 'results').length}</strong></div><div className="stats-legend"><i />Agent 분석 결과는 검토 후 확정해 주세요.</div></div><div className="requests-table"><div className="table-head request-table-grid"><span>요청</span><span>요청자</span><span>접수 경로</span><span>접수일</span><span>처리 단계</span><span /></div>{requests.map((request) => <button key={request.id} className="request-table-grid request-table-row" onClick={() => onOpen(request.id)}><span className="request-table-title"><span className="request-table-id">{request.id}</span><strong>{request.title}</strong></span><span>{request.requester}</span><span>{request.channel}</span><span>{request.received}</span><span><StatusChip label={request.stage === 'results' ? 'Agent 2 분석 완료' : '항목 확인 필요'} tone={request.stage === 'results' ? 'green' : 'amber'} /></span><ChevronRight size={16} /></button>)}</div><div className="table-note"><Sparkles size={15} />Agent가 생성한 항목과 판단은 담당자가 확인·수정한 뒤 다음 단계로 진행합니다.</div></div>
}

function RequestDetail({ request, project, onBack, onUpdate, onRemove, onAdd, onRunAgentTwo, onChangeScope, notify }: { request: ChangeRequest; project: Project; onBack: () => void; onUpdate: (id: string, patch: Partial<RequestItem>) => void; onRemove: (id: string) => void; onAdd: () => void; onRunAgentTwo: () => void; onChangeScope: (id: string, scope: ItemScope) => void; notify: (message: string) => void }) {
  return <div className="page-wrap request-detail-page"><button className="back-link" onClick={onBack}><ArrowLeft size={15} />변경 요청 목록</button><PageHeading eyebrow={`${project.name} · ${request.id}`} title={request.title} description={`${request.requester} · ${request.channel} 접수 · ${request.received}`}><button className="secondary-button" onClick={() => notify('원문과 분석 상태를 내보냅니다. (데모)')}><MoreHorizontal size={17} />작업</button></PageHeading><WorkflowSteps stage={request.stage} /><div className="detail-grid"><div className="detail-main-column"><section className="content-section original-section"><SectionHeading eyebrow="SOURCE · ORIGINAL TEXT" title="요청 원문" /><div className="original-message"><div className="message-meta"><span className="message-avatar">{request.requester.slice(0, 1)}</span><span><strong>{request.requester}</strong><small>{request.channel} · 원문 보존</small></span><span className="verified-mark"><LockKeyhole size={13} />등록 후 수정 불가</span></div><p>{request.originalText}</p></div></section><section className="content-section item-section"><div className="item-section-heading"><SectionHeading eyebrow="AGENT 1 · DECOMPOSITION" title="요청 항목 확인" /><span className="agent-result-chip"><Sparkles size={13} />항목화 완료 · 데모 결과</span></div><p className="section-helper">원문에서 분리한 요청 단위입니다. 분석 전에 항목을 수정하거나 추가할 수 있습니다.</p><div className="item-list">{request.items.map((item, index) => <article className="decomposed-item" key={item.id}><div className="item-number">{String(index + 1).padStart(2, '0')}</div><div className="item-edit-area"><div className="item-edit-top"><TypeTag>{item.kind}</TypeTag>{request.stage === 'results' && item.scope && <ScopePill scope={item.scope} />}<button className="item-remove" aria-label="요청 항목 삭제" onClick={() => onRemove(item.id)}><X size={15} /></button></div><textarea value={item.content} onChange={(event) => onUpdate(item.id, { content: event.target.value })} aria-label={`요청 항목 ${index + 1}`} />{request.stage === 'results' && <><p className="scope-reason">{item.reason}</p><EvidenceCard item={item} /></>}</div></article>)}</div><button className="add-item-button" onClick={onAdd}><Plus size={15} />항목 추가</button>{request.stage === 'review' ? <div className="analysis-next"><div><Info size={16} /><span><strong>항목을 확인한 뒤 Agent 2 분석을 진행하세요.</strong><small>현재 기준선 문서에서 관련 근거와 범위를 비교합니다.</small></span></div><button className="primary-button" onClick={onRunAgentTwo}><Sparkles size={16} />항목 반영하고 Agent 2 실행<ArrowRight size={15} /></button></div> : <div className="analysis-next result-ready"><div><CheckCircle2 size={17} /><span><strong>Agent 2 분석이 완료되었습니다.</strong><small>결과는 AI 제안이며 확정 판단 전 검토가 필요합니다.</small></span></div><button className="secondary-button" onClick={() => notify('검토 결과를 저장했습니다. (데모)')}><Check size={15} />검토 완료</button></div>}</section></div><aside className="detail-side-column"><section className="agent-panel"><div className="agent-panel-heading"><span><Sparkles size={15} /></span><div><strong>Brand Message Agent</strong><small>요청 분석 요약</small></div><span className="agent-panel-status">{request.stage === 'results' ? '완료' : '검토 중'}</span></div><div className="agent-step"><span className="step-check done"><Check size={13} /></span><div><strong>Agent 1 · 요청 항목화</strong><small>원문에서 {request.items.length}개 항목을 분리했어요.</small></div></div><div className="agent-step"><span className={`step-check ${request.stage === 'results' ? 'done' : 'pending'}`}>{request.stage === 'results' ? <Check size={13} /> : <Clock3 size={13} />}</span><div><strong>Agent 2 · 근거 검색 및 범위 판단</strong><small>{request.stage === 'results' ? '기준선 문서에서 근거를 찾았습니다.' : '항목 확인 후 실행할 수 있어요.'}</small></div></div>{request.stage === 'results' && <div className="agent-summary"><span>분석 요약</span><div><ScopePill scope="IN_SCOPE" /><b>{request.items.filter((item) => item.scope === 'IN_SCOPE').length}</b><ScopePill scope="UNCLEAR" /><b>{request.items.filter((item) => item.scope === 'UNCLEAR').length}</b><ScopePill scope="OUT_OF_SCOPE" /><b>{request.items.filter((item) => item.scope === 'OUT_OF_SCOPE').length}</b></div></div>}<div className="agent-disclaimer"><Info size={14} /><span>에이전트의 판단은 참고 결과입니다. 담당자가 근거를 확인하고 최종 범위를 결정합니다.</span></div></section><section className="content-section decision-panel"><SectionHeading eyebrow="PM REVIEW" title="범위 판단" /><p>각 항목의 근거를 확인하고 판단을 지정하세요.</p>{request.items.map((item) => <div className="decision-item" key={item.id}><strong>{item.content}</strong><div className="scope-control">{(['IN_SCOPE', 'UNCLEAR', 'OUT_OF_SCOPE'] as ItemScope[]).map((scope) => <button key={scope} className={`${item.scope === scope ? 'selected' : ''} ${scope.toLowerCase()}`} onClick={() => onChangeScope(item.id, scope)}>{scopeLabel[scope]}</button>)}</div></div>)}</section><div className="side-hint"><MessageSquareText size={16} /><span>확인이 필요한 내용은 요청자에게 질문으로 남길 수 있습니다.</span><button onClick={() => notify('질문 등록은 API 연결 후 활성화됩니다.')} aria-label="질문 추가"><Plus size={15} /></button></div></aside></div></div>
}

function WorkflowSteps({ stage }: { stage: ChangeRequest['stage'] }) {
  const active = stage === 'results' ? 5 : 3
  const steps = ['원문 등록', 'Agent 1 항목화', '항목 검토', 'Agent 2 범위 분석', '결과 확인']
  return <div className="workflow-steps">{steps.map((step, index) => <div className={`workflow-step ${index + 1 < active ? 'done' : index + 1 === active ? 'current' : ''}`} key={step}><span>{index + 1 < active ? <Check size={13} /> : `0${index + 1}`}</span><strong>{step}</strong>{index < steps.length - 1 && <i />}</div>)}</div>
}

function EvidenceCard({ item }: { item: RequestItem }) {
  return <div className="evidence-card"><div className="evidence-heading"><span><FileCheck2 size={14} />근거 문서</span><span className="relevance">관련도 84%</span></div><blockquote>“{item.evidence}”</blockquote><div className="evidence-source"><FileText size={13} /><span>{item.evidenceSource}</span><button aria-label="근거 문서 보기"><ArrowRight size={13} /></button></div></div>
}

function SectionHeading({ eyebrow, title, action, onAction }: { eyebrow: string; title: string; action?: string; onAction?: () => void }) {
  return <div className="section-heading"><div><span>{eyebrow}</span><h2>{title}</h2></div>{action && <button onClick={onAction}>{action}<ArrowRight size={14} /></button>}</div>
}

function StatusChip({ label, tone }: { label: string; tone: 'green' | 'amber' | 'blue' }) {
  return <span className={`status-chip ${tone}`}><i />{label}</span>
}

function ScopePill({ scope }: { scope: ItemScope }) {
  return <span className={`scope-pill ${scope.toLowerCase()}`}><i />{scopeLabel[scope]}</span>
}

function TypeTag({ children }: { children: ReactNode }) {
  return <span className="type-tag">{children}</span>
}

function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="form-field"><span>{label}</span>{children}</label>
}

function Dialog({ title, kicker, onClose, onSubmit, submitLabel, children }: { title: string; kicker: string; onClose: () => void; onSubmit: (event: FormEvent<HTMLFormElement>) => void; submitLabel: string; children: ReactNode }) {
  return <div className="dialog-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}><section className="dialog-panel" role="dialog" aria-modal="true" aria-labelledby="dialog-title"><header className="dialog-heading"><div><span>{kicker}</span><h2 id="dialog-title">{title}</h2></div><button className="icon-button" aria-label="닫기" onClick={onClose}><X size={18} /></button></header><form onSubmit={onSubmit}>{children}<div className="dialog-actions"><button type="button" className="secondary-button" onClick={onClose}>취소</button><button type="submit" className="primary-button"><Plus size={15} />{submitLabel}</button></div></form></section></div>
}

function BaselineDocumentPicker({ project, documents, initialIds, onClose, onSave }: { project: Project; documents: ProjectDocument[]; initialIds: string[]; onClose: () => void; onSave: (documentIds: string[], effectiveDate: string, reason: string) => void }) {
  const [selectedIds, setSelectedIds] = useState(initialIds)
  const [category, setCategory] = useState('전체 문서')
  const [search, setSearch] = useState('')
  const [effectiveDate, setEffectiveDate] = useState(new Date().toISOString().slice(0, 10))
  const [reason, setReason] = useState(project.baseline === '미지정' ? '최초 기준선 지정' : '기준 문서 업데이트')
  const categories = ['전체 문서', '계약서', 'SOW', '명세서', '기타']
  const filteredDocuments = documents.filter((document) => {
    const matchesCategory = category === '전체 문서' || document.type === category
    const matchesSearch = `${document.title} ${document.fileName}`.toLowerCase().includes(search.toLowerCase())
    return matchesCategory && matchesSearch
  })
  const toggleDocument = (id: string) => setSelectedIds((current) => current.includes(id) ? current.filter((value) => value !== id) : [...current, id])
  const toggleVisible = () => {
    const visibleIds = filteredDocuments.map((document) => document.id)
    const allVisibleSelected = visibleIds.length > 0 && visibleIds.every((id) => selectedIds.includes(id))
    setSelectedIds((current) => allVisibleSelected ? current.filter((id) => !visibleIds.includes(id)) : [...new Set([...current, ...visibleIds])])
  }

  return <div className="dialog-backdrop baseline-picker-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}><section className="dialog-panel baseline-picker" role="dialog" aria-modal="true" aria-labelledby="baseline-picker-title">
    <header className="dialog-heading"><div><span>BASELINE DOCUMENTS · {project.name}</span><h2 id="baseline-picker-title">등록된 문서 불러오기</h2><p>기준선에 포함할 문서를 선택하고 적용 정보를 입력하세요.</p></div><button className="icon-button" aria-label="닫기" onClick={onClose}><X size={18} /></button></header>
    <div className="picker-current"><span className="baseline-active-icon"><FileCheck2 size={16} /></span><span><small>현재 적용 기준선</small><strong>{project.baseline}</strong></span><span className="picker-next-version">저장 시 {project.baseline === '미지정' ? 'v00' : `v${String((Number(project.baseline.slice(1)) || 0) + 1).padStart(2, '0')}`} 생성</span></div>
    <div className="picker-controls"><div className="picker-tabs" role="tablist" aria-label="문서 유형">{categories.map((item) => <button key={item} role="tab" aria-selected={category === item} className={category === item ? 'selected' : ''} onClick={() => setCategory(item)}>{item}</button>)}</div><label className="picker-search"><Search size={15} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="문서명 검색" /></label></div>
    <div className="picker-list"><div className="picker-list-head"><label><input type="checkbox" checked={filteredDocuments.length > 0 && filteredDocuments.every((document) => selectedIds.includes(document.id))} onChange={toggleVisible} />현재 목록 전체 선택</label><span>{selectedIds.length}개 선택됨</span></div>{filteredDocuments.length ? filteredDocuments.map((document) => <label className={`picker-document ${selectedIds.includes(document.id) ? 'selected' : ''}`} key={document.id}><input type="checkbox" checked={selectedIds.includes(document.id)} onChange={() => toggleDocument(document.id)} /><span className="file-type-icon"><FileText size={16} /></span><span className="picker-document-name"><strong>{document.title}</strong><small>{document.fileName}</small></span><TypeTag>{document.type}</TypeTag><span className="picker-doc-version">{document.version}</span><span className="picker-effective">{document.effective}</span><StatusChip label={document.indexing} tone={document.indexing === '완료' ? 'green' : 'blue'} /></label>) : <div className="picker-empty">선택한 유형의 등록 문서가 없습니다.</div>}</div>
    <div className="picker-meta"><label><span>기준 적용일</span><input type="date" value={effectiveDate} onChange={(event) => setEffectiveDate(event.target.value)} required /></label><label><span>변경 사유</span><input value={reason} onChange={(event) => setReason(event.target.value)} placeholder="기준선 변경 사유" required /></label></div>
    <footer className="picker-footer"><span><Info size={14} />새 기준선은 선택 문서의 현재 버전을 기준으로 생성됩니다.</span><div><button className="secondary-button" onClick={onClose}>취소</button><button className="primary-button" disabled={!selectedIds.length || !effectiveDate || !reason.trim()} onClick={() => onSave(selectedIds, effectiveDate, reason.trim())}><Check size={15} />기준선 저장</button></div></footer>
  </section></div>
}

function BaselineHistoryDialog({ project, baselines, onClose }: { project: Project; baselines: BaselineVersion[]; onClose: () => void }) {
  return <div className="dialog-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}><section className="dialog-panel history-panel" role="dialog" aria-modal="true" aria-labelledby="history-title"><header className="dialog-heading"><div><span>BASELINE VERSIONS</span><h2 id="history-title">기준선 이력</h2></div><button className="icon-button" aria-label="닫기" onClick={onClose}><X size={18} /></button></header><div className="history-list">{baselines.map((baseline) => <div className={`history-entry ${baseline.version === project.baseline ? 'current' : ''}`} key={baseline.id}><span className="history-version">{baseline.version}</span><span><strong>{baseline.version === project.baseline ? '현재 적용 중' : baseline.reason}</strong><small>{baseline.effectiveDate} · 기준 문서 {baseline.documentIds.length}건 · {baseline.createdAt}</small></span>{baseline.version === project.baseline && <i>CURRENT</i>}</div>)}</div>{!baselines.length && <div className="picker-empty">등록된 기준선 이력이 없습니다.</div>}<p className="history-note"><Info size={14} />기준선 버전은 문서 구성과 적용일을 함께 보존합니다.</p></section></div>
}

export default App