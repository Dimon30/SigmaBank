"""Attach the owner and source location from the selected immutable snapshot."""


def objects_cte(assessment):
    return assessment+""", object_locations AS (
 SELECT l.key AS entity,
        CASE WHEN p.key='backend-code' THEN 'backend/' WHEN p.key='frontend-code' THEN 'frontend/' ELSE '' END ||
          (l.value->>'file') AS source_file,
        CASE WHEN jsonb_typeof(l.value->'line')='number' THEN (l.value->>'line')::int END AS source_line
 FROM details d,LATERAL jsonb_each(d.payload) p,
 LATERAL jsonb_each(CASE WHEN jsonb_typeof(p.value->'locations')='object' THEN p.value->'locations' ELSE '{}'::jsonb END) l
 WHERE d.run_id=(SELECT id FROM current_run)
), object_rows AS (
 SELECT a.*,
 md5(a.part||chr(31)||a.name||chr(31)||a.display_unit) AS focus_id,
 CASE WHEN a.entity LIKE '%#%' THEN replace(substring(a.entity from '#/?(.*)$'),'[0]','')
      WHEN a.entity ~ '^(api|fns-common|integration-mocks):' THEN
        regexp_replace(a.entity,'^(api|fns-common|integration-mocks):ru[.]smartcredit[.](api[.]|fns[.]|mocks[.])?','')
      WHEN a.entity ~ '^ru[.]smartcredit[.]' THEN regexp_replace(a.entity,'^ru[.]smartcredit[.](api[.]|fns[.]|mocks[.])?','')
      WHEN a.entity='project' THEN CASE WHEN a.part='backend' THEN 'Все модули backend' ELSE 'Весь frontend' END
      WHEN a.entity='api' THEN 'Модуль api — все тесты'
      WHEN a.entity='build' THEN a.component||' — вся JS-сборка'
      WHEN a.entity='browser-journey' THEN a.component||' — браузерный сценарий'
      WHEN a.entity IN ('LCP','INP','CLS','browser') THEN a.component||' — вход и открытие кабинета'
      WHEN a.component='runtime' THEN
        CASE WHEN a.entity LIKE '%component=%' THEN coalesce(substring(a.entity from 'component=([^, ]+)'),'')||
          CASE WHEN a.entity LIKE '%result=%' THEN ' ('||substring(a.entity from 'result=([^, ]+)')||')' ELSE '' END
        WHEN a.entity LIKE '%uri=%' THEN coalesce(substring(a.entity from 'method=([^, ]+)'),'HTTP')||' '||substring(a.entity from 'uri=([^, ]+)')
        ELSE a.entity END
      ELSE a.entity END AS object_name,
 coalesce(l.source_file,cl.source_file,
   CASE WHEN a.entity ~ '^(client-web|bank-web|shared)/src/.*[.](ts|tsx)$' THEN 'frontend/'||a.entity
        WHEN a.entity LIKE '%#%' AND a.component IN ('client-web','bank-web','shared') THEN 'frontend/'||split_part(a.entity,'#',1)
        WHEN a.metric IN ('ca','ce','instability') AND a.entity ~ '^(api|fns-common|integration-mocks):' THEN
          'backend/'||split_part(a.entity,':',1)||'/src/main/kotlin/'||replace(split_part(a.entity,':',2),'.','/')||'/'
        WHEN a.entity='build' THEN 'frontend/'||a.component||'/dist/'
        WHEN a.component='ci' THEN '.github/workflows/ci.yml'
        END) AS source_file,
 l.source_line,
 CASE WHEN a.metric IN ('cycles','architecture.violations') THEN
   (SELECT string_agg((p.value -> (CASE WHEN a.metric='cycles' THEN 'cycles' ELSE 'violations' END))::text, E'\n')
    FROM details d,LATERAL jsonb_each(d.payload) p
    WHERE d.run_id=(SELECT id FROM current_run) AND
      ((a.component='backend' AND p.key='backend-code') OR (a.component='frontend' AND p.key='frontend-code')))
   ELSE NULL END AS object_context
 FROM assessed a LEFT JOIN object_locations l ON l.entity=a.entity
 LEFT JOIN LATERAL (
   SELECT f.source_file FROM object_locations f
   WHERE l.source_file IS NULL AND a.metric IN ('cbo','lcom4','rfc','wmc')
     AND position(':'||a.entity||'.' in f.entity)>0
   ORDER BY f.source_file LIMIT 1
 ) cl ON true
), located AS (
 SELECT o.*,
 CASE WHEN metric IN ('cycles','architecture.violations') AND object_context IS NOT NULL THEN
        CASE WHEN metric='cycles' THEN 'Группы связанных компонентов: ' ELSE 'Нарушенные зависимости: ' END||object_context
      WHEN source_file IS NOT NULL THEN source_file||CASE WHEN source_line IS NOT NULL THEN ':'||source_line::text ELSE '' END
      WHEN component='runtime' THEN 'Серия runtime-метрик; не отдельная функция'
      WHEN component='load' THEN 'tests/load/scenario.js — контрольный сценарий'
      WHEN entity IN ('browser-journey','LCP','INP','CLS','browser') THEN 'tests/e2e/specs/ — уровень браузерного сценария'
      WHEN entity='api' THEN 'backend/api — покрытие всего модуля'
      WHEN entity='project' THEN 'Уровень графа зависимостей; состав ниже'
      ELSE 'Место в исходниках не сохранено в этом снимке' END AS source_location
 FROM object_rows o
)
"""
