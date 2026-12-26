"""Verify FlowMind source delivery."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import stat
from zipfile import BadZipFile, ZipFile

MANIFEST = "FLOWMIND-MANIFEST.json"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def canonical(mode, commit, files):
    return (json.dumps(dict(version=1, mode=mode, commit=commit, files=files),
                       sort_keys=True, indent=2) + "\n").encode()


def verify(path, expected_commit=None):
    if path.stat().st_size > 256 * 1024**2:
        raise ValueError("Oversized archive")
    digest = sha(path.read_bytes())
    if Path(str(path) + ".sha256").read_text("ascii") != f"{digest}  {path.name}\n":
        raise ValueError("Archive digest or filename mismatch")
    with ZipFile(path) as bundle:
        entries = bundle.infolist()
        if len(entries) != len(SOURCES) + 1 or sum(e.file_size for e in entries) > 256 * 1024**2:
            raise ValueError("Unexpected archive size or file count")
        remaining = {MANIFEST, *SOURCES}
        files = {}
        for entry in entries:
            name = entry.filename
            if (entry.orig_filename != name or name not in remaining
                    or stat.S_IFMT(entry.external_attr >> 16) not in (0, stat.S_IFREG)):
                raise ValueError(f"Invalid archive entry {name!r}")
            remaining.remove(name)
            if name != MANIFEST:
                files[name] = sha(bundle.read(entry))
        raw = bundle.read(MANIFEST)
        manifest = json.loads(raw)
        mode, commit = manifest["mode"], manifest["commit"]
        if (mode not in ("commit", "worktree") or not re.fullmatch("[a-f0-9]{40}", commit)
                or bundle.comment != commit.encode() or raw != canonical(mode, commit, files)
                or (expected_commit is not None and (mode != "commit" or commit != expected_commit))):
            raise ValueError("Manifest, source hashes or expected commit mismatch")
        return mode, commit, len(files), digest


# Exact, reviewed file paths. Keep in sync with additions and removals in delivery roots.
SOURCES = frozenset("""
.dockerignore
.gitignore
README.md
ai/carrier/Dockerfile
ai/carrier/server.py
ai/carrier/warehouse.py
ai/eval/README.md
ai/eval/plan_quality.py
ai/eval/planning.py
ai/eval/planning_bandit.py
ai/eval/retrieval.py
ai/eval/reviewer_1b_recorded.json
ai/eval/reviewer_cases.json
ai/eval/reviewer_challenge.json
ai/eval/reviewer_compare.py
ai/eval/reviewer_examples.md
ai/eval/reviewer_examples.py
ai/eval/reviewer_extended.json
ai/eval/reviewer_extended.md
ai/eval/reviewer_holdout.json
ai/eval/reviewer_score.py
ai/eval/run.py
ai/knowledge/Dockerfile
ai/knowledge/manual.md
ai/knowledge/requirements.txt
ai/knowledge/search.py
ai/knowledge/tenant_index.py
ai/mcp/check.py
ai/mcp/requirements.txt
ai/mcp/warehouse.py
ai/smoke.py
compose.nacos.yaml
compose.trial.yaml
compose.yaml
demo/U18__fulfillment.sql
demo/U20__paging.sql
demo/U22__count.sql
demo/V10__workers.sql
demo/V11__ledger.sql
demo/V12__planning.sql
demo/V13__team.sql
demo/V14__profiles.sql
demo/V15__fair.sql
demo/V16__mcp.sql
demo/V17__routes.sql
demo/V18__fulfillment.sql
demo/V19__access.sql
demo/V20__paging.sql
demo/V22__count.sql
demo/V2__consistency.sql
demo/V3__indexes.sql
demo/V4__events.sql
demo/V5__requests.sql
demo/V6__agent.sql
demo/V7__flow.sql
demo/V8__harness.sql
demo/V9__studio.sql
demo/assistant.cjs
demo/dashboard.cjs
demo/db.py
demo/dispatch.py
demo/empty.sql
demo/env.ps1
demo/fetch-embedding.py
demo/fetch-model.py
demo/fetch-reviewer.py
demo/flow.cjs
demo/flow_seed.sql
demo/flowmind.cjs
demo/migrate.py
demo/monitor-check.py
demo/monitor.ps1
demo/redis.ps1
demo/resilience.py
demo/schema.sql
demo/seed.sql
demo/start.ps1
demo/stop.ps1
demo/submit-check.py
demo/team.cjs
demo/trial.sql
demo/ui.cjs
demo/verify.py
docs/acceptance.md
docs/analysis-v23.png
docs/analysis-v24.png
docs/inbox-v24.png
docs/flow-v22.png
docs/agent-runtime.md
docs/agent-tools.md
docs/agent-value.md
docs/backend-review.md
docs/business-demo.md
docs/delivery.md
docs/deploy-v21.md
docs/deployment.md
docs/employee-user-bind/ACCEPTANCE_employee-user-bind.md
docs/employee-user-bind/ALIGNMENT_employee-user-bind.md
docs/employee-user-bind/CONSENSUS_employee-user-bind.md
docs/employee-user-bind/FINAL_employee-user-bind.md
docs/employee-user-bind/TODO_employee-user-bind.md
docs/evidence/alerts.png
docs/evidence/dispatch.txt
docs/evidence/grafana.png
docs/evidence/jmeter.json
docs/evidence/maven.txt
docs/external-mcp.md
docs/flow-domain.md
docs/flow-harness.md
docs/flow-v18.md
docs/flow-v19.md
docs/flow-v20.md
docs/flow-v21.md
docs/flow-web.md
docs/flowmind/acceptance.md
docs/flowmind/design.md
docs/flowmind/feedback-runtime.md
docs/flowmind/flow.png
docs/flowmind/knowledge.png
docs/flowmind/procurement-agents.md
docs/flowmind/small-model.md
docs/flowmind/studio.png
docs/flowmind/team-acceptance.md
docs/flowmind/v12.md
docs/flowmind/workers.md
docs/messaging.md
docs/mms-architecture-overview.png
docs/mms-architecture-overview.svg
docs/planning.md
docs/portfolio.md
docs/profiles.md
docs/reconciliation.png
docs/release-v21.md
docs/reviewer-evidence.md
docs/service-health.md
docs/sql-performance.md
docs/team-planning.md
docs/team-runtime.md
docs/tenant-rag.md
docs/workspace.png
material-management-system-app/.gitignore
material-management-system-app/README.md
material-management-system-app/docs/API_REFERENCE.md
material-management-system-app/docs/DATABASE_DESIGN.md
material-management-system-app/docs/DEPLOYMENT_GUIDE.md
material-management-system-app/docs/Project_Description.md
material-management-system-app/docs/agent-runtime.md
material-management-system-app/docs/planning-feedback.md
material-management-system-app/mms-common/pom.xml
material-management-system-app/mms-common/src/main/java/org/mms/agent/AgentRuntime.java
material-management-system-app/mms-common/src/main/java/org/mms/config/RedisConfig.java
material-management-system-app/mms-common/src/main/java/org/mms/exception/BusinessException.java
material-management-system-app/mms-common/src/main/java/org/mms/exception/GlobalExceptionHandler.java
material-management-system-app/mms-common/src/main/java/org/mms/feign/PermissionFeignService.java
material-management-system-app/mms-common/src/main/java/org/mms/feign/UserFeignService.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/AnnouncementDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/DepartmentDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/EmployeeDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/FeedbackDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/MaterialApplicationDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/MaterialDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/MaterialInboundDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/MaterialOutboundDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/MaterialTypeDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/NewsDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/PermissionDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/TransportationDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/UserDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/UserProfileDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/VehicleDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/dto/WarehouseDto.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Announcement.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Department.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Employee.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Feedback.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Material.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/MaterialApplication.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/MaterialInbound.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/MaterialOutbound.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/MaterialType.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/News.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Permission.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Transportation.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/User.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Vehicle.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/entity/Warehouse.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/AnnouncementRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/BindUserRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/DepartmentRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/EmployeeRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/FeedbackCreateRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/FeedbackReplyRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialApplicationCreateRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialApplicationReviewRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialApplicationUpdateRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialInboundRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialInboundReviewRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialOutboundRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialOutboundReviewRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/MaterialTypeRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/NewsRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/PermissionUpdateRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/TransportationRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/UserLoginRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/UserRegisterRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/UserUpdateRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/VehicleRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/request/WarehouseRequest.java
material-management-system-app/mms-common/src/main/java/org/mms/pojo/util/ResponseMessage.java
material-management-system-app/mms-common/src/main/java/org/mms/security/CurrentUser.java
material-management-system-app/mms-common/src/main/java/org/mms/security/InventoryBoundary.java
material-management-system-app/mms-gateway/pom.xml
material-management-system-app/mms-gateway/src/main/java/org/mms/GatewayApplication.java
material-management-system-app/mms-gateway/src/main/java/org/mms/filter/AuthGlobalFilter.java
material-management-system-app/mms-gateway/src/main/java/org/mms/filter/RequestIdFilter.java
material-management-system-app/mms-gateway/src/main/java/org/mms/security/JwtService.java
material-management-system-app/mms-gateway/src/main/java/org/mms/sentinel/SentinelGatewayConfig.java
material-management-system-app/mms-gateway/src/main/resources/application.properties
material-management-system-app/mms-material-service/pom.xml
material-management-system-app/mms-material-service/src/main/java/org/mms/MaterialServiceApplication.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentPlanner.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentProfiles.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentRuntime.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentStore.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AgentTools.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/AssistantResources.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/InventoryTools.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/KnowledgeTools.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/ModelBudget.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/ModelGateway.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/ProfileController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/ai/ReviewerExamples.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/InventoryReportController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/MaterialApplicationController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/MaterialController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/MaterialInboundController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/MaterialOutboundController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/MaterialTypeController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/flow/FlowController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/flow/FlowDelivery.java
material-management-system-app/mms-material-service/src/main/java/org/mms/flow/FlowDeliveryMetrics.java
material-management-system-app/mms-material-service/src/main/java/org/mms/flow/FlowService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/InboundRepository.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/InventoryLists.java
material-management-system-app/mms-material-service/src/main/java/org/mms/controller/InventoryInboxController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/InventoryInbox.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/MaterialApplicationRepository.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/MaterialRepository.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/MaterialTypeRepository.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/OutboundRepository.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/UserLookup.java
material-management-system-app/mms-material-service/src/main/java/org/mms/repository/WarehouseLookup.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/InboundService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/MaterialApplicationService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/MaterialService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/MaterialTypeService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/OutboundService.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/ApplicationSubmission.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/InboundServiceImpl.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/MaterialApplicationServiceImpl.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/MaterialServiceImpl.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/MaterialTypeServiceImpl.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/OutboundServiceImpl.java
material-management-system-app/mms-material-service/src/main/java/org/mms/service/impl/StockLedger.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/FactCheck.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/McpClient.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/McpController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/PlanningController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/PlanningLoop.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/SpecialistTools.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/StudioController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/StudioQueue.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/StudioWorker.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamController.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamExperts.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamQueue.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamRegistry.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamRuntime.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TeamWorker.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TenantSearch.java
material-management-system-app/mms-material-service/src/main/java/org/mms/studio/TicketPlugin.java
material-management-system-app/mms-material-service/src/main/resources/agent-evaluation.json
material-management-system-app/mms-material-service/src/main/resources/application.properties
material-management-system-app/mms-material-service/src/main/resources/reviewer-examples.json
material-management-system-app/mms-material-service/src/test/benchmark.py
material-management-system-app/mms-material-service/src/test/java/org/mms/ai/AgentProfilesTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/ai/AgentRuntimeTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/ai/InventoryToolsTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/ai/ModelBudgetTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/ai/ReviewerExamplesTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/controller/MaterialAccessTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/DeliveryMysqlTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/FlowDeliveryMetricsTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/FlowMysqlAccessTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/FlowMysqlBenchmarkTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/FlowPagingTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/flow/FlowServiceTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/repository/InventoryListsTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/repository/InventoryInboxTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/service/impl/InventoryTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/AgentRuntimeTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/FactCheckTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/McpClientTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/PlanningLoopTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/ReviewerReplayTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/StudioCrashMysqlTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/StudioGrantTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/StudioMysqlLeaseTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/TeamExpertsTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/TeamQueueTest.java
material-management-system-app/mms-material-service/src/test/java/org/mms/studio/TeamWorkerTest.java
material-management-system-app/mms-system-service/pom.xml
material-management-system-app/mms-system-service/src/main/java/org/mms/SystemServiceApplication.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/AnnouncementController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/FeedbackController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/FileController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/NewsController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/StockAlertController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/TransportationController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/VehicleController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/controller/WarehouseController.java
material-management-system-app/mms-system-service/src/main/java/org/mms/events/StockDeliveries.java
material-management-system-app/mms-system-service/src/main/java/org/mms/events/StockEventPump.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/AnnouncementRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/FeedbackRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/NewsRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/TransportationRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/VehicleRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/repository/WarehouseRepository.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/AnnouncementService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/FeedbackService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/FileService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/NewsService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/TransportationService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/VehicleService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/WarehouseService.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/AnnouncementServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/FeedbackServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/FileServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/NewsServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/TransportationServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/VehicleServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/service/impl/WarehouseServiceImpl.java
material-management-system-app/mms-system-service/src/main/java/org/mms/task/TransportationAutoReleaseTask.java
material-management-system-app/mms-system-service/src/main/resources/application.properties
material-management-system-app/mms-system-service/src/test/java/org/mms/SystemBoundaryTest.java
material-management-system-app/mms-system-service/src/test/java/org/mms/events/StockEventPumpTest.java
material-management-system-app/mms-user-service/pom.xml
material-management-system-app/mms-user-service/src/main/java/org/mms/UserServiceApplication.java
material-management-system-app/mms-user-service/src/main/java/org/mms/config/PasswordEncoderConfig.java
material-management-system-app/mms-user-service/src/main/java/org/mms/controller/DepartmentController.java
material-management-system-app/mms-user-service/src/main/java/org/mms/controller/EmployeeController.java
material-management-system-app/mms-user-service/src/main/java/org/mms/controller/PermissionController.java
material-management-system-app/mms-user-service/src/main/java/org/mms/controller/UserController.java
material-management-system-app/mms-user-service/src/main/java/org/mms/repository/DepartmentRepository.java
material-management-system-app/mms-user-service/src/main/java/org/mms/repository/EmployeeRepository.java
material-management-system-app/mms-user-service/src/main/java/org/mms/repository/PermissionRepository.java
material-management-system-app/mms-user-service/src/main/java/org/mms/repository/UserRepository.java
material-management-system-app/mms-user-service/src/main/java/org/mms/security/JwtService.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/DepartmentCache.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/DepartmentService.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/EmployeeService.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/PermissionService.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/UserService.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/impl/DepartmentServiceImpl.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/impl/EmployeeServiceImpl.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/impl/PermissionServiceImpl.java
material-management-system-app/mms-user-service/src/main/java/org/mms/service/impl/UserServiceImpl.java
material-management-system-app/mms-user-service/src/main/resources/application.properties
material-management-system-app/mms-user-service/src/test/java/org/mms/InvitationTest.java
material-management-system-app/mms-user-service/src/test/java/org/mms/UserBoundaryTest.java
material-management-system-app/mms-user-service/src/test/java/org/mms/service/DepartmentCacheTest.java
material-management-system-app/pom.xml
material-management-system-app/sql/migration_employee_user_bind.sql
material-management-system-app/sql/migration_transportation_expected_time.sql
material-management-system-app/sql/migration_urgency.sql
material-management-system-vue/.gitignore
material-management-system-vue/COMPONENT_DOCS.md
material-management-system-vue/README.md
material-management-system-vue/USER_MANUAL.md
material-management-system-vue/index.html
material-management-system-vue/jsconfig.json
material-management-system-vue/package-lock.json
material-management-system-vue/package.json
material-management-system-vue/public/favicon.ico
material-management-system-vue/public/inventory-cover.svg
material-management-system-vue/src/App.vue
material-management-system-vue/src/assets/emergency-theme.css
material-management-system-vue/src/assets/global.css
material-management-system-vue/src/assets/work.css
material-management-system-vue/src/components/AssistantInspector.vue
material-management-system-vue/src/components/MenuLine.vue
material-management-system-vue/src/components/PageFooter.vue
material-management-system-vue/src/components/InventoryInbox.vue
material-management-system-vue/src/components/TopBar.vue
material-management-system-vue/src/main.js
material-management-system-vue/src/plugins/assistant.js
material-management-system-vue/src/plugins/axios.js
material-management-system-vue/src/plugins/inventory.js
material-management-system-vue/src/plugins/paging.js
material-management-system-vue/src/router/index.js
material-management-system-vue/src/stores/announcement.ts
material-management-system-vue/src/stores/application.ts
material-management-system-vue/src/stores/department.ts
material-management-system-vue/src/stores/employee.ts
material-management-system-vue/src/stores/feedback.ts
material-management-system-vue/src/stores/inbound.ts
material-management-system-vue/src/stores/material.ts
material-management-system-vue/src/stores/materialType.ts
material-management-system-vue/src/stores/news.ts
material-management-system-vue/src/stores/outbound.ts
material-management-system-vue/src/stores/permission.ts
material-management-system-vue/src/stores/project/menu.ts
material-management-system-vue/src/stores/project/permission.ts
material-management-system-vue/src/stores/project/project.ts
material-management-system-vue/src/stores/project/role.ts
material-management-system-vue/src/stores/transportation.ts
material-management-system-vue/src/stores/user.ts
material-management-system-vue/src/stores/vehicle.ts
material-management-system-vue/src/stores/warehouse.ts
material-management-system-vue/src/views/AdminFrame.vue
material-management-system-vue/src/views/Assistant.vue
material-management-system-vue/src/views/DashboardView.vue
material-management-system-vue/src/views/Flow.vue
material-management-system-vue/src/views/WorkflowMap.vue
material-management-system-vue/src/views/FrontFrame.vue
material-management-system-vue/src/views/FrontFrame_Pro.vue
material-management-system-vue/src/views/InvestigationReport.vue
material-management-system-vue/src/views/TeamStudio.vue
material-management-system-vue/src/views/auth/LoginView.vue
material-management-system-vue/src/views/auth/LoginView_Pro.vue
material-management-system-vue/src/views/auth/RegisterView.vue
material-management-system-vue/src/views/front/AnnounceView.vue
material-management-system-vue/src/views/front/NewsView.vue
material-management-system-vue/src/views/front/PersonalCenterView.vue
material-management-system-vue/src/views/front/SearchResults.vue
material-management-system-vue/src/views/pages/AnnouncementManage.vue
material-management-system-vue/src/views/pages/ApplicationManage.vue
material-management-system-vue/src/views/pages/DepartmentManage.vue
material-management-system-vue/src/views/pages/Documents.vue
material-management-system-vue/src/views/pages/EmployeeManage.vue
material-management-system-vue/src/views/pages/FeedbackManage.vue
material-management-system-vue/src/views/pages/MaterialIOutboundManage.vue
material-management-system-vue/src/views/pages/MaterialInboundManage.vue
material-management-system-vue/src/views/pages/MaterialManage.vue
material-management-system-vue/src/views/pages/MaterialTypeManage.vue
material-management-system-vue/src/views/pages/NewsDetail.vue
material-management-system-vue/src/views/pages/NewsManage.vue
material-management-system-vue/src/views/pages/PermissionManage.vue
material-management-system-vue/src/views/pages/StockAnalysis.vue
material-management-system-vue/src/views/pages/TransportationManage.vue
material-management-system-vue/src/views/pages/VehicleManage.vue
material-management-system-vue/src/views/pages/WarehouseManage.vue
material-management-system-vue/tests/container.mjs
material-management-system-vue/tests/workspace.mjs
material-management-system-vue/tests/trace.mjs
material-management-system-vue/vite.config.js
ops/Backend.Dockerfile
ops/Web.Dockerfile
ops/agent_value.py
ops/check_monitors.py
ops/deliver.py
ops/delivery_smoke.py
ops/external_mcp_smoke.py
ops/failover.py
ops/fair_smoke.py
ops/flow_contention.py
ops/flow_smoke.py
ops/grafana/boards/agent.json
ops/grafana/boards/inventory.json
ops/grafana/boards/recovery.json
ops/grafana/provisioning/dashboards/boards.yml
ops/grafana/provisioning/datasources/prometheus.yml
ops/harness_smoke.py
ops/load/reads.jmx
ops/load/run.py
ops/monitor_probe.py
ops/mysql_probe.py
ops/nginx.conf
ops/package.py
ops/page_probe.py
ops/planning_smoke.py
ops/preflight.py
ops/profile_smoke.py
ops/prometheus-local.yml
ops/prometheus.yml
ops/qwen_probe.py
ops/rag_smoke.py
ops/recovery.py
ops/recovery_probe.py
ops/count_probe.py
ops/registry_smoke.py
ops/rules.test.yml
ops/rules.yml
ops/smoke.py
ops/studio_smoke.py
ops/team_bench.py
ops/team_load.md
ops/team_load.py
ops/team_smoke.py
ops/test_agent_value.py
ops/test_failover.py
ops/test_preflight.py
ops/test_recovery.py
ops/test_release.py
ops/trial_http.py
ops/trace_probe.py
ops/trace_storage.py
ops/trace_demo.py
ops/trace_live.py
ops/test_trace_live.py
ops/alertmanager.production.yml
ops/trace_agent.py
ops/trace_acl.py
ops/trace_alert.py
ops/trace-alerts.yml
docs/trace-storage.md
docs/trace-alerts.md
ops/trace_report.py
ops/trace_grafana.py
ops/trace_collector.py
ops/test_trace_probe.py
ops/trace_gateway.py
ops/trial_invite.py
ops/verify_release.py
ops/worker_smoke.py
""".strip().splitlines())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--expected-commit")
    args = parser.parse_args()
    try:
        print("Verified", *verify(args.archive, args.expected_commit))
    except (OSError, ValueError, TypeError, KeyError, BadZipFile) as error:
        raise SystemExit(f"Release rejected — {error}")
