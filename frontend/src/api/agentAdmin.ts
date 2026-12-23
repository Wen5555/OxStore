import { request } from './request'
import type {
  AgentAuditPage,
  AgentAuditQuery,
  KnowledgePolicy,
  KnowledgePolicyInput,
  PolicyCategory,
  SandboxChatRequest,
  SandboxChatResponse,
} from '../types/agentAdmin'

export function listKnowledge(category?: PolicyCategory, published?: boolean) {
  return request<KnowledgePolicy[]>({
    url: '/admin/agent/knowledge',
    method: 'GET',
    params: { category, published },
  })
}

export function createKnowledge(input: KnowledgePolicyInput) {
  return request<KnowledgePolicy>({ url: '/admin/agent/knowledge', method: 'POST', data: input })
}

export function updateKnowledge(id: number, input: KnowledgePolicyInput) {
  return request<KnowledgePolicy>({
    url: `/admin/agent/knowledge/${id}`,
    method: 'PUT',
    data: { title: input.title, content: input.content, published: input.published },
  })
}

export function deleteKnowledge(id: number) {
  return request<{ id: number }>({ url: `/admin/agent/knowledge/${id}`, method: 'DELETE' })
}

export function listAgentAudits(query: AgentAuditQuery) {
  return request<AgentAuditPage>({ url: '/admin/agent/audit-logs', method: 'GET', params: query })
}

export function runAgentSandbox(input: SandboxChatRequest) {
  return request<SandboxChatResponse>({ url: '/admin/agent/sandbox/chat', method: 'POST', data: input })
}
