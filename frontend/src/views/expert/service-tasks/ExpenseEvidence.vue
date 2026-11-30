<template>
  <div class="evidence">
    <p>受益专家　{{ beneficiary }}　·　{{ String(claim.beneficiary) === String(claim.applicant) ? '专家本人申报' : '经办代报（账号 ' + claim.applicant + '）' }}</p>
    <p>任职批次 {{ claim.settlementId ?? '历史未记录' }}　·　标准 {{ claim.standardVersion }}　·　申报金额 {{ money(claim.submitted) }}</p>
    <p>申报说明　{{ claim.reason || '无' }}</p>
    <p v-if="claim.serviceFacts">履约依据　{{ claim.serviceFacts }}</p>
    <p v-if="claim.reportReference">已通过的正式成果　{{ claim.reportReference }}</p>
    <div v-if="claim.fileId || claim.reportFileId && showReport" class="documents">
      <el-button v-if="claim.fileId" plain @click="downloadDocument(orderId,claim.fileId,claim.voucherName)">
        下载凭证 · {{ claim.voucherName || '服务凭证' }}（版本 {{ claim.fileVersion }}）
      </el-button>
      <el-button v-if="claim.reportFileId && showReport" plain @click="downloadDocument(orderId,claim.reportFileId,claim.reportFileName)">
        下载成果 · {{ claim.reportFileName || '正式报告' }}
      </el-button>
    </div>
  </div>
</template>

<script setup>
import { downloadDocument } from '@/api/expert/serviceTask'
defineProps({ claim: Object, beneficiary: String, orderId: String, showReport: Boolean })
const format = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })
const money = amount => format.format(amount || 0)
</script>
<style scoped>
.evidence p { margin: 5px 0; line-height: 1.6; overflow-wrap: anywhere; }
.documents { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0; }
.documents .el-button { margin: 0; max-width: 100%; height: auto; white-space: normal; }
</style>
