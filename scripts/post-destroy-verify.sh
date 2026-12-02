#!/usr/bin/env sh
set -eu

REGION="${AWS_REGION:-us-east-1}"

echo "## Post-Destroy Verification (${REGION})"
echo ""
echo "- **RDS instances:** $(aws rds describe-db-instances --region "$REGION" --query 'DBInstances[].DBInstanceIdentifier' --output text || echo 'none')"
echo "- **RDS manual snapshots:** $(aws rds describe-db-snapshots --region "$REGION" --snapshot-type manual --query 'DBSnapshots[].DBSnapshotIdentifier' --output text || echo 'none')"
echo "- **NAT Gateways:** $(aws ec2 describe-nat-gateways --region "$REGION" --filter Name=state,Values=pending,available --query 'NatGateways[].NatGatewayId' --output text || echo 'none')"
echo "- **Unattached EIPs:** $(aws ec2 describe-addresses --region "$REGION" --query 'Addresses[?AssociationId==null].AllocationId' --output text || echo 'none')"
echo "- **Load Balancers:** $(aws elbv2 describe-load-balancers --region "$REGION" --query 'LoadBalancers[].LoadBalancerName' --output text || echo 'none')"
echo "- **Available ENIs:** $(aws ec2 describe-network-interfaces --region "$REGION" --filters Name=status,Values=available --query 'NetworkInterfaces[].NetworkInterfaceId' --output text || echo 'none')"
echo "- **Ephemeral Log Groups (/ecs/fincore, /aws/lambda/fincore):** $(aws logs describe-log-groups --region "$REGION" --query "logGroups[?contains(logGroupName, 'fincore-ephemeral')].logGroupName" --output text || echo 'none')"
echo "- **Secrets Manager (planned deletion):** $(aws secretsmanager list-secrets --region "$REGION" --include-planned-deletion --query "SecretList[?contains(Name, 'fincore')].Name" --output text || echo 'none')"
echo "- **S3 buckets matching fincore:** $(aws s3api list-buckets --query "Buckets[?contains(Name, 'fincore')].Name" --output text || echo 'none')"
echo "- **ECR images in fincore-payments:** $(aws ecr list-images --region "$REGION" --repository-name fincore-payments --query 'length(imageIds)' --output text 2>/dev/null || echo '0')"
