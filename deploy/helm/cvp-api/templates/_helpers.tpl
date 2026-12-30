{{- define "cvp.name" -}}{{ .Chart.Name }}{{- end -}}
{{- define "cvp.labels" -}}
app.kubernetes.io/name: {{ include "cvp.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}
{{- define "cvp.selector" -}}
app.kubernetes.io/name: {{ include "cvp.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}
{{- define "cvp.image" -}}
{{- if .Values.image.digest -}}{{ .Values.image.repository }}@{{ .Values.image.digest }}{{- else -}}{{ .Values.image.repository }}:{{ .Values.image.tag }}{{- end -}}
{{- end -}}
{{- define "cvp.podSecurity" -}}
runAsNonRoot: true
runAsUser: 10001
runAsGroup: 10001
fsGroup: 10001
seccompProfile: {type: RuntimeDefault}
{{- end -}}
{{- define "cvp.containerSecurity" -}}
allowPrivilegeEscalation: false
readOnlyRootFilesystem: true
capabilities: {drop: ["ALL"]}
{{- end -}}
{{- define "cvp.env" -}}
- name: SPRING_PROFILES_ACTIVE
  value: {{ .Values.springProfiles | quote }}
- name: CVP_DB_URL
  value: {{ .Values.database.url | quote }}
- name: CVP_SECURITY_AUDIENCE
  value: {{ .Values.security.audience | quote }}
{{- with .Values.security.selfServiceIssuer }}
- name: CVP_SELF_SERVICE_ISSUER
  value: {{ . | quote }}
{{- end }}
{{- range $i, $r := .Values.security.realms }}
- name: CVP_SECURITY_REALMS_{{ $i }}_ISSUER
  value: {{ $r.issuer | quote }}
- name: CVP_SECURITY_REALMS_{{ $i }}_JWKSETURI
  value: {{ $r.jwkSetUri | quote }}
{{- end }}
- name: JAVA_TOOL_OPTIONS
  value: "-Djava.io.tmpdir=/tmp"
{{- end -}}
