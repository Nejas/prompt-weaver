"""Validate the mobile specification against the Gateway's actual request model.

Run with backend's Python environment plus PyYAML and jsonschema available.
No services or provider credentials are needed.
"""
import sys
from pathlib import Path

import pytest
import yaml
from jsonschema import Draft202012Validator
from pydantic import ValidationError

MOBILE = Path(__file__).resolve().parents[2]
BACKEND = MOBILE.parent / "backend"
sys.path.insert(0, str(BACKEND))
sys.path.insert(0, str(BACKEND / "generated"))

from services.gateway.main import GenerateBody

SPEC = yaml.safe_load((MOBILE / "openapi/gateway.openapi.yaml").read_text(encoding="utf-8"))
SCHEMAS = SPEC["components"]["schemas"]
REQUEST = Draft202012Validator(SCHEMAS["GenerateRequest"])
RESPONSE = Draft202012Validator(SCHEMAS["GenerationResult"])


def test_generation_schemas_are_valid():
    Draft202012Validator.check_schema(REQUEST.schema)
    Draft202012Validator.check_schema(RESPONSE.schema)


@pytest.mark.parametrize("body", [
    {"message": "Question"},
    {"message": "Question", "local_prompt": "Explain simply"},
    {"message": "Question", "template_version_id": "v1", "parameters": {"topic": "Recursion"}},
    {"message": "Question", "template_version_id": "v1"},
    {"message": "Question", "template_version_id": "v1", "rule_set_id": "rules"},
    {"message": "Question", "local_prompt": None, "template_version_id": None, "parameters": {}},
    {"message": "Question", "local_prompt": "Explain simply", "template_version_id": None},
    {"message": "Question", "template_version_id": "v1", "local_prompt": None},
])
def test_spec_and_gateway_accept_same_modes(body):
    REQUEST.validate(body)
    GenerateBody.model_validate(body)


@pytest.mark.parametrize("extra", [
    {"local_prompt": "Local", "template_version_id": "v1"},
    {"parameters": {"topic": "Recursion"}},
    {"rule_set_id": "rules"},
    {"local_prompt": "Local", "parameters": {"topic": "Recursion"}},
    {"local_prompt": ""},
    {"local_prompt": " "},
    {"local_prompt": "x" * 12001},
    {"template_version_id": " "},
    {"template_version_id": "x" * 129},
    {"message": ""},
    {"message": " "},
    {"message": "x" * 12001},
    {"parameters": None},
])
def test_spec_and_gateway_reject_same_invalid_requests(extra):
    body = {"message": "Question", **extra}
    assert not REQUEST.is_valid(body)
    with pytest.raises(ValidationError):
        GenerateBody.model_validate(body)


@pytest.mark.parametrize("template_id", [None, "v1"])
def test_response_allows_plain_and_template_modes_and_fractional_usage(template_id):
    RESPONSE.validate({
        "template_version_id": template_id, "rule_set_id": None,
        "model": "provider/model", "response": "Answer", "usage": {"tokens": 4, "cost": 0.25},
    })


def test_generation_requires_bearer_auth_and_uses_updated_schema():
    operation = SPEC["paths"]["/api/v1/prompts/generate"]["post"]
    assert operation["security"] == [{"bearerAuth": []}]
    assert operation["requestBody"]["content"]["application/json"]["schema"] == {
        "$ref": "#/components/schemas/GenerateRequest",
    }
